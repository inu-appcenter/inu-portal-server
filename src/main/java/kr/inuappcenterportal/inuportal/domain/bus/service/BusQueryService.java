package kr.inuappcenterportal.inuportal.domain.bus.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import kr.inuappcenterportal.inuportal.domain.bus.dto.BusArrivalCacheSnapshot;
import kr.inuappcenterportal.inuportal.domain.bus.dto.BusArrivalItemDto;
import kr.inuappcenterportal.inuportal.domain.bus.dto.BusHistoryResponseDto;
import kr.inuappcenterportal.inuportal.domain.bus.dto.BusRouteSectionResponseDto;
import kr.inuappcenterportal.inuportal.domain.bus.dto.BusStopAliasDto;
import kr.inuappcenterportal.inuportal.domain.bus.entity.BusArrivalHistory;
import kr.inuappcenterportal.inuportal.domain.bus.entity.BusRouteSection;
import kr.inuappcenterportal.inuportal.domain.bus.entity.BusServiceConfig;
import kr.inuappcenterportal.inuportal.domain.bus.entity.BusStopAlias;
import kr.inuappcenterportal.inuportal.domain.bus.entity.BusTargetStop;
import kr.inuappcenterportal.inuportal.domain.bus.repository.BusArrivalHistoryRepository;
import kr.inuappcenterportal.inuportal.domain.bus.repository.BusRouteSectionRepository;
import kr.inuappcenterportal.inuportal.domain.bus.repository.BusServiceConfigRepository;
import kr.inuappcenterportal.inuportal.domain.bus.repository.BusStopAliasRepository;
import kr.inuappcenterportal.inuportal.domain.bus.repository.BusTargetStopRepository;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyErrorCode;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyException;
import kr.inuappcenterportal.inuportal.global.service.RedisService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * 사용자 버스 정보 조회 전용 서비스.
 * 컴파일 단계에서 외부 공공데이터 API(BusApiService) 의존성을 갖지 않아
 * 사용자 요청 스레드가 외부 API 지연으로 블로킹되지 않도록 보장한다.
 */
@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(readOnly = true)
public class BusQueryService {

    public static final String SERVICE_STATUS_CONFIG_KEY = "BUS_SERVICE_STATUS";

    private final BusArrivalHistoryRepository busArrivalHistoryRepository;
    private final BusRouteSectionRepository busRouteSectionRepository;
    private final BusTargetStopRepository busTargetStopRepository;
    private final BusStopAliasRepository busStopAliasRepository;
    private final BusServiceConfigRepository busServiceConfigRepository;
    private final RedisService redisService;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    @Value("${bus.cache.max-stale-seconds:60}")
    private long maxStaleSeconds = 60L;

    public boolean isBusServiceEnabled() {
        return busServiceConfigRepository.findByConfigKey(SERVICE_STATUS_CONFIG_KEY)
                .map(BusServiceConfig::isBooleanTrue)
                .orElse(true);
    }

    public List<BusArrivalItemDto> getRealtimeArrivals(String bstopId) {
        if (bstopId == null || bstopId.isBlank()) {
            return new ArrayList<>();
        }

        if (!isBusServiceEnabled()) {
            throw new MyException(MyErrorCode.BUS_ARRIVAL_UNAVAILABLE);
        }

        // 심야 미수집 시간대(01:00~04:59)는 장애가 아닌 운행 종료이므로 정상 빈 목록 반환
        int currentHour = LocalTime.now(clock).getHour();
        if (currentHour >= 1 && currentHour < 5) {
            return new ArrayList<>();
        }

        // 콤마(,)로 여러 정류소 ID가 들어온 경우 각 정류소별로 분할 조회 (하나라도 503이면 전체 503 전파)
        if (bstopId.contains(",")) {
            String[] ids = bstopId.split(",");
            List<BusArrivalItemDto> combined = new ArrayList<>();
            for (String id : ids) {
                String trimmedId = id.trim();
                if (!trimmedId.isBlank()) {
                    combined.addAll(getRealtimeArrivals(trimmedId));
                }
            }
            return combined.stream()
                    .filter(distinctByKey(item -> (item.getRouteId() != null ? item.getRouteId() : "")
                            + "_" + (item.getBusId() != null ? item.getBusId() : "")
                            + "_" + (item.getBstopId() != null ? item.getBstopId() : "")))
                    .collect(Collectors.toList());
        }

        String redisKey = BusArrivalCacheSnapshot.KEY_PREFIX + bstopId.trim();
        String cachedJson;
        try {
            cachedJson = redisService.getValue(redisKey);
        } catch (Exception e) {
            log.error("Redis에서 버스 스냅샷 조회 실패 - bstopId: {}", bstopId, e);
            throw new MyException(MyErrorCode.BUS_ARRIVAL_UNAVAILABLE);
        }

        if (cachedJson == null || cachedJson.isBlank()) {
            log.warn("버스 도착 정보 스냅샷 캐시 없음 - bstopId: {}", bstopId);
            throw new MyException(MyErrorCode.BUS_ARRIVAL_UNAVAILABLE);
        }

        BusArrivalCacheSnapshot snapshot;
        try {
            snapshot = objectMapper.readValue(cachedJson, BusArrivalCacheSnapshot.class);
        } catch (Exception e) {
            log.error("Redis 버스 스냅샷 역직렬화 실패 - bstopId: {}", bstopId, e);
            throw new MyException(MyErrorCode.BUS_ARRIVAL_UNAVAILABLE);
        }

        if (snapshot == null || snapshot.getUpdatedAt() <= 0L) {
            throw new MyException(MyErrorCode.BUS_ARRIVAL_UNAVAILABLE);
        }

        long ageMillis = clock.millis() - snapshot.getUpdatedAt();
        if (ageMillis > maxStaleSeconds * 1000L) {
            log.warn("버스 도착 정보 스냅샷 만료(미갱신 {}ms > 허용 {}ms) - bstopId: {}",
                    ageMillis, maxStaleSeconds * 1000L, bstopId);
            throw new MyException(MyErrorCode.BUS_ARRIVAL_UNAVAILABLE);
        }

        return new ArrayList<>(snapshot.getItems() != null ? snapshot.getItems() : List.of());
    }

    @Transactional
    public List<BusStopAliasDto> getStopAliases() {
        List<BusStopAlias> list = busStopAliasRepository.findAll();
        if (list.isEmpty()) {
            List<BusStopAlias> defaults = List.of(
                    BusStopAlias.builder()
                            .bstopId("164000395").bstopName("인천대입구역 2번출구").stopAlias("인입")
                            .stopNotice("※ 8시 ~ 10시에는 매우 혼잡해요. 계단에서 줄서기를 꼭 지켜주세요.")
                            .memo("인입런 메인 출발 정류소").build(),
                    BusStopAlias.builder()
                            .bstopId("164000396").bstopName("인천대입구역 1번출구").stopAlias("인입")
                            .stopNotice("※ 에스컬레이터가 있어 이동하기 편리합니다.")
                            .memo("인입런 1번출구 정류소").build(),
                    BusStopAlias.builder()
                            .bstopId("164000648").bstopName("인천대입구역.롯데몰").stopAlias("인입")
                            .stopNotice("※ 청라에서 오셨나요? 이 정류장에서 환승도 좋은 선택지에요.")
                            .memo("인입런 롯데몰 정류소").build(),
                    BusStopAlias.builder()
                            .bstopId("164000403").bstopName("지식정보단지역 3번출구").stopAlias("지정단")
                            .stopNotice("※ 엘리베이터를 타면 정류장을 쉽게 찾을 수 있어요.")
                            .memo("지정단런 출발 정류소").build(),
                    BusStopAlias.builder()
                            .bstopId("164000404").bstopName("지식정보단지역 2번출구").stopAlias("지정단")
                            .stopNotice("※ 6-1번 하교 정류소")
                            .memo("지정단런 하교 정류소").build(),
                    BusStopAlias.builder()
                            .bstopId("164000385").bstopName("인천대 정문(길 건너)").stopAlias("정문")
                            .stopNotice("※ 인문대 학생들이 이용하기 좋아요.")
                            .memo("하교 정문 정류소").build(),
                    BusStopAlias.builder()
                            .bstopId("164000386").bstopName("인천대 정문(앞)").stopAlias("정문")
                            .stopNotice("※ 정류장 위치를 꼭 확인해주세요!")
                            .memo("하교 정문앞 정류소").build(),
                    BusStopAlias.builder()
                            .bstopId("164000377").bstopName("인천대 공과대학").stopAlias("공대")
                            .stopNotice("※ 이 곳은 출발지라 도착 정보가 표시되지 않습니다.\n자연대 정류장을 참고해주세요.")
                            .memo("하교 공과대 출발 정류소").build(),
                    BusStopAlias.builder()
                            .bstopId("164000499").bstopName("인천대 공과대학").stopAlias("공대")
                            .stopNotice("※ 공과대학 종점 하차 정류소")
                            .memo("8번/46번 등교 공과대 종점").build(),
                    BusStopAlias.builder()
                            .bstopId("164000376").bstopName("인천대 공과대학").stopAlias("공대")
                            .stopNotice("※ 6-1번 공과대학 종점")
                            .memo("6-1번 등교 공과대 종점").build(),
                    BusStopAlias.builder()
                            .bstopId("164000378").bstopName("인천대 자연과학대학").stopAlias("자연대")
                            .stopNotice("※ 오후 4~6시에는 사람이 몰려 버스가 정차하지 않을 수 있어요. 공과대학 정류장 이용을 추천해요.")
                            .memo("하교 자연대 정류소").build(),
                    BusStopAlias.builder()
                            .bstopId("164000375").bstopName("인천대 자연과학대학").stopAlias("자연대")
                            .stopNotice("※ 자연과학대학 하차 정류소")
                            .memo("등교 자연대 종점방면 정류소").build(),
                    BusStopAlias.builder()
                            .bstopId("164000751").bstopName("인천대 송도캠퍼스(기숙사)").stopAlias("기숙사")
                            .stopNotice("※ 암벽장 앞, 기숙사 근처에 위치해 있어요.\n※ 버스가 오지 않을 때는 공과대 정류장을 이용해보세요!")
                            .memo("하교 기숙사 정류소").build(),
                    BusStopAlias.builder()
                            .bstopId("164000763").bstopName("인천대 송도캠퍼스(기숙사)").stopAlias("기숙사")
                            .stopNotice("※ 순환41번 기숙사 종점 하차 정류소")
                            .memo("41번 등교 기숙사 종점").build(),
                    BusStopAlias.builder()
                            .bstopId("164000752").bstopName("인천대북문").stopAlias("북문")
                            .stopNotice("※ 북문 정류소")
                            .memo("북문 하교 방면").build(),
                    BusStopAlias.builder()
                            .bstopId("164000762").bstopName("인천대북문").stopAlias("북문")
                            .stopNotice("※ 북문 정류소")
                            .memo("41번 등교 북문 방면").build()
            );
            busStopAliasRepository.saveAll(defaults);
            list = busStopAliasRepository.findAll();
        }

        return list.stream()
                .map(a -> BusStopAliasDto.builder()
                        .id(a.getId())
                        .bstopId(a.getBstopId())
                        .bstopName(a.getBstopName())
                        .stopAlias(a.getStopAlias())
                        .stopNotice(a.getStopNotice())
                        .memo(a.getMemo())
                        .build())
                .collect(Collectors.toList());
    }

    public BusHistoryResponseDto getHistory(String bstopId, String targetDateStr) {
        LocalDate targetDate = (targetDateStr != null && !targetDateStr.isBlank())
                ? LocalDate.parse(targetDateStr, DateTimeFormatter.ISO_LOCAL_DATE)
                : LocalDate.now(clock);

        LocalDateTime startOfDay = targetDate.atStartOfDay();
        LocalDateTime endOfDay = targetDate.atTime(LocalTime.MAX);

        List<BusArrivalHistory> historyList = busArrivalHistoryRepository
                .findByBstopIdAndCreateDateBetweenOrderByCreateDateAsc(bstopId, startOfDay, endOfDay);

        Map<String, String> sectionRouteMap = busRouteSectionRepository.findAll().stream()
                .filter(s -> s.getRouteId() != null && s.getRouteNo() != null)
                .collect(Collectors.toMap(
                        BusRouteSection::getRouteId,
                        BusRouteSection::getRouteNo,
                        (existing, replacement) -> existing
                ));

        List<BusHistoryResponseDto.HistoryRecord> records = new ArrayList<>();
        Map<String, LocalDateTime> lastArrivalSeen = new HashMap<>();

        for (BusArrivalHistory h : historyList) {
            Integer restStops = h.getRestStopCount();
            Integer estimateTime = h.getArrivalEstimateTime();

            boolean isArriving = (restStops != null && restStops <= 1)
                    || (estimateTime != null && estimateTime > 0 && estimateTime <= 90);
            if (!isArriving) {
                continue;
            }

            String vehicleKey = (h.getBusNumPlate() != null && !h.getBusNumPlate().isBlank())
                    ? h.getBusNumPlate()
                    : (h.getRouteId() + "_" + h.getCreateDate().getMinute());

            LocalDateTime lastTime = lastArrivalSeen.get(vehicleKey);
            if (lastTime != null && h.getCreateDate().isBefore(lastTime.plusMinutes(7))) {
                continue;
            }
            lastArrivalSeen.put(vehicleKey, h.getCreateDate());

            String routeNo = sectionRouteMap.get(h.getRouteId());
            if (routeNo == null || routeNo.isBlank()) {
                routeNo = (h.getRouteNo() != null) ? h.getRouteNo() : "";
            }

            records.add(BusHistoryResponseDto.HistoryRecord.builder()
                    .id(h.getId())
                    .routeId(h.getRouteId())
                    .routeNo(routeNo)
                    .busNumPlate(h.getBusNumPlate())
                    .restStopCount(h.getRestStopCount())
                    .arrivalEstimateTime(h.getArrivalEstimateTime())
                    .arrivalTime(h.getCreateDate())
                    .build());
        }

        Integer averageInterval = calculateAverageIntervalForDayOfWeek(bstopId, targetDate.getDayOfWeek());

        return BusHistoryResponseDto.builder()
                .bstopId(bstopId)
                .targetDate(targetDate.toString())
                .dayOfWeek(targetDate.getDayOfWeek().name())
                .historyRecords(records)
                .averageIntervalSeconds(averageInterval)
                .build();
    }

    public List<BusRouteSectionResponseDto> getRouteSections(String category) {
        List<BusRouteSection> sections = (category != null && !category.isBlank())
                ? busRouteSectionRepository.findByCategory(category)
                : busRouteSectionRepository.findAll();

        return sections.stream()
                .map(section -> {
                    BusRouteSectionResponseDto dto = BusRouteSectionResponseDto.from(section);
                    String alias = busStopAliasRepository.findByBstopId(section.getStartBstopId())
                            .map(BusStopAlias::getStopAlias)
                            .orElseGet(() -> busTargetStopRepository.findByBstopId(section.getStartBstopId())
                                    .map(BusTargetStop::getStopAlias)
                                    .orElse(null));

                    return BusRouteSectionResponseDto.builder()
                            .id(dto.getId())
                            .sectionName(dto.getSectionName())
                            .category(dto.getCategory())
                            .tabName(dto.getTabName())
                            .routeNo(dto.getRouteNo())
                            .routeId(dto.getRouteId())
                            .startBstopId(dto.getStartBstopId())
                            .startBstopName(dto.getStartBstopName())
                            .startBstopAlias(alias)
                            .endBstopId(dto.getEndBstopId())
                            .endBstopName(dto.getEndBstopName())
                            .busNotice(dto.getBusNotice())
                            .routeNotice(dto.getRouteNotice())
                            .stops(dto.getStops())
                            .build();
                })
                .collect(Collectors.toList());
    }

    private Integer calculateAverageIntervalForDayOfWeek(String bstopId, DayOfWeek dayOfWeek) {
        LocalDate today = LocalDate.now(clock);
        List<Long> intervals = new ArrayList<>();

        for (int i = 1; i <= 4; i++) {
            LocalDate pastDate = today.minusWeeks(i);
            while (pastDate.getDayOfWeek() != dayOfWeek) {
                pastDate = pastDate.minusDays(1);
            }

            LocalDateTime startOfDay = pastDate.atStartOfDay();
            LocalDateTime endOfDay = pastDate.atTime(LocalTime.MAX);

            List<BusArrivalHistory> logs = busArrivalHistoryRepository
                    .findByBstopIdAndCreateDateBetweenOrderByCreateDateAsc(bstopId, startOfDay, endOfDay);

            for (int j = 1; j < logs.size(); j++) {
                LocalDateTime prevTime = logs.get(j - 1).getCreateDate();
                LocalDateTime currTime = logs.get(j).getCreateDate();
                long diffSeconds = Duration.between(prevTime, currTime).getSeconds();
                if (diffSeconds > 120 && diffSeconds < 3600) {
                    intervals.add(diffSeconds);
                }
            }
        }

        if (intervals.isEmpty()) {
            return null;
        }

        double avg = intervals.stream().mapToLong(Long::longValue).average().orElse(0.0);
        return (int) avg;
    }

    private static <T> Predicate<T> distinctByKey(Function<? super T, ?> keyExtractor) {
        Set<Object> seen = ConcurrentHashMap.newKeySet();
        return t -> seen.add(keyExtractor.apply(t));
    }
}
