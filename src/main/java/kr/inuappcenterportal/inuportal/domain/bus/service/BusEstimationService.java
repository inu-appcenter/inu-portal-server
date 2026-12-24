package kr.inuappcenterportal.inuportal.domain.bus.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import kr.inuappcenterportal.inuportal.domain.bus.dto.BusArrivalItemDto;
import kr.inuappcenterportal.inuportal.domain.bus.entity.BusArrivalHistory;
import kr.inuappcenterportal.inuportal.domain.bus.entity.BusRouteSection;
import kr.inuappcenterportal.inuportal.domain.bus.repository.BusArrivalHistoryRepository;
import kr.inuappcenterportal.inuportal.domain.bus.repository.BusRouteSectionRepository;
import kr.inuappcenterportal.inuportal.global.service.RedisService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * 정상 수집 시 기점 위치 등으로 실시간 응답에서 누락된 노선에 대해
 * 최근 4주 동일 요일·시간대 실측 이력 기반 추정 도착 시간을 보강하는 서비스.
 * 공공데이터 장애 시에는 BusScheduler가 이 서비스를 호출하지 않는다.
 */
@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(readOnly = true)
public class BusEstimationService {

    private final BusRouteSectionRepository busRouteSectionRepository;
    private final BusArrivalHistoryRepository busArrivalHistoryRepository;
    private final RedisService redisService;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public List<BusArrivalItemDto> augmentWithEstimatedArrivals(String bstopId, List<BusArrivalItemDto> realTimeArrivals) {
        List<BusArrivalItemDto> result = new ArrayList<>(realTimeArrivals);

        // 심야 운행 종료 시간대(00:30 ~ 05:00)에는 추정 계산을 스킵해 불필요한 DB 연산 방지
        LocalTime currentTime = LocalTime.now(clock);
        if ((currentTime.isAfter(LocalTime.of(0, 30)) && currentTime.isBefore(LocalTime.of(5, 0)))
                || currentTime.equals(LocalTime.of(0, 30))) {
            return result;
        }

        List<BusRouteSection> targetSections = busRouteSectionRepository.findByStartBstopId(bstopId);
        if (targetSections.isEmpty()) {
            targetSections = busRouteSectionRepository.findAll().stream()
                    .filter(s -> s.getStartBstopId() != null && s.getStartBstopId().equals(bstopId))
                    .collect(Collectors.toList());
        }

        Set<String> liveRouteIds = result.stream()
                .map(BusArrivalItemDto::getRouteId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        for (BusRouteSection section : targetSections) {
            String routeId = section.getRouteId();
            if (routeId != null && !liveRouteIds.contains(routeId)) {
                BusArrivalItemDto estimatedItem = calculateEstimatedArrivalForRoute(bstopId, routeId, section.getRouteNo());
                if (estimatedItem != null) {
                    result.add(estimatedItem);
                }
            }
        }

        return result;
    }

    private BusArrivalItemDto calculateEstimatedArrivalForRoute(String bstopId, String routeId, String routeNo) {
        if (bstopId == null || routeId == null) {
            return null;
        }

        String estKey = "bus_est:" + bstopId + ":" + routeId;
        String cachedEst = redisService.getValue(estKey);
        if (cachedEst != null && !cachedEst.isBlank()) {
            if ("NONE".equals(cachedEst)) {
                return null;
            }
            try {
                BusArrivalItemDto item = objectMapper.readValue(cachedEst, BusArrivalItemDto.class);
                if (item.getObservedAt() != null) {
                    long elapsedSec = Math.max(0L, (clock.millis() - item.getObservedAt()) / 1000);
                    int baseSec = item.getEstimatedArrivalSeconds() != null ? item.getEstimatedArrivalSeconds() : 0;
                    if (baseSec > 0) {
                        int dynamicRemaining = Math.max(60, baseSec - (int) elapsedSec);
                        return item.toBuilder()
                                .arrivalEstimateTime(String.valueOf(dynamicRemaining))
                                .estimatedArrivalSeconds(dynamicRemaining)
                                .build();
                    }
                }
                return item;
            } catch (Exception e) {
                log.error("추정치 캐시 역직렬화 실패 - bstopId: {}, routeId: {}", bstopId, routeId, e);
            }
        }

        LocalDateTime now = LocalDateTime.now(clock);
        LocalTime currentTime = now.toLocalTime();

        if ((currentTime.isAfter(LocalTime.of(0, 30)) && currentTime.isBefore(LocalTime.of(5, 0)))
                || currentTime.equals(LocalTime.of(0, 30))) {
            redisService.storeValueWithExpire(estKey, "NONE", 180, TimeUnit.SECONDS);
            return null;
        }

        LocalDateTime todayStart = now.toLocalDate().atStartOfDay();
        Optional<BusArrivalHistory> lastTodayOpt = busArrivalHistoryRepository
                .findFirstByBstopIdAndRouteIdAndCreateDateBetweenOrderByCreateDateDesc(bstopId, routeId, todayStart, now);

        List<Integer> remainingSecondsList = new ArrayList<>();
        for (int i = 1; i <= 4; i++) {
            LocalDate pastDate = now.toLocalDate().minusWeeks(i);
            LocalDateTime startWindow = pastDate.atTime(currentTime);
            LocalDateTime endWindow = startWindow.plusMinutes(45);

            Optional<BusArrivalHistory> pastLogOpt = busArrivalHistoryRepository
                    .findFirstByBstopIdAndRouteIdAndCreateDateBetweenOrderByCreateDateAsc(bstopId, routeId, startWindow, endWindow);

            if (pastLogOpt.isPresent()) {
                long diff = Duration.between(startWindow, pastLogOpt.get().getCreateDate()).getSeconds();
                if (diff > 0 && diff <= 45 * 60) {
                    remainingSecondsList.add((int) diff);
                }
            }
        }

        if (remainingSecondsList.size() < 2) {
            redisService.storeValueWithExpire(estKey, "NONE", 180, TimeUnit.SECONDS);
            return null;
        }

        Collections.sort(remainingSecondsList);
        int medianSeconds = remainingSecondsList.get(remainingSecondsList.size() / 2);

        if (lastTodayOpt.isPresent()) {
            long secondsSinceLast = Duration.between(lastTodayOpt.get().getCreateDate(), now).getSeconds();
            if (secondsSinceLast >= 60 && secondsSinceLast <= 30 * 60) {
                medianSeconds = Math.max(60, medianSeconds);
            }
        }

        BusArrivalItemDto estimated = BusArrivalItemDto.builder()
                .observedAt(clock.millis())
                .bstopId(bstopId)
                .routeId(routeId)
                .routeNo(routeNo)
                .arrivalEstimateTime(String.valueOf(medianSeconds))
                .estimatedArrivalSeconds(medianSeconds)
                .latestStopName("과거 기록 기반")
                .estimationNotice(String.format("최근 %d주 동일 요일·시간대 운행 이력 통계 기반 예상", remainingSecondsList.size()))
                .congestion("2")
                .build();

        try {
            redisService.storeValueWithExpire(estKey, objectMapper.writeValueAsString(estimated), 180, TimeUnit.SECONDS);
        } catch (Exception e) {
            log.error("추정치 캐시 저장 실패 - key: {}", estKey, e);
        }

        return estimated;
    }
}
