package kr.inuappcenterportal.inuportal.domain.bus.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import kr.inuappcenterportal.inuportal.domain.bus.dto.BusArrivalCacheSnapshot;
import kr.inuappcenterportal.inuportal.domain.bus.dto.BusArrivalItemDto;
import kr.inuappcenterportal.inuportal.domain.bus.entity.BusRouteSection;
import kr.inuappcenterportal.inuportal.domain.bus.entity.BusTargetStop;
import kr.inuappcenterportal.inuportal.domain.bus.repository.BusArrivalHistoryRepository;
import kr.inuappcenterportal.inuportal.domain.bus.repository.BusRouteSectionRepository;
import kr.inuappcenterportal.inuportal.domain.bus.repository.BusTargetStopRepository;
import kr.inuappcenterportal.inuportal.global.service.RedisService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class BusScheduler {

    private static final long SNAPSHOT_TTL_SECONDS = 300L;
    private static final long LEGACY_CACHE_TTL_SECONDS = 40L;
    private static final long INTER_STOP_DELAY_MS = 300L;

    private final BusApiService busApiService;
    private final BusTargetStopRepository busTargetStopRepository;
    private final BusArrivalHistoryRepository busArrivalHistoryRepository;
    private final BusRouteSectionRepository busRouteSectionRepository;
    private final RedisService redisService;
    private final ObjectMapper objectMapper;
    private final BusQueryService busQueryService;
    private final BusEstimationService busEstimationService;
    private final BusApiCircuitBreaker circuitBreaker;
    private final BusHistoryPersistenceService busHistoryPersistenceService;
    private final Clock clock;

    /**
     * 30초 간격(이전 실행 완료 후 fixedDelay)으로 관리 대상 정류장의 실시간 버스 도착 정보를 수집해 Redis 스냅샷과 이력에 반영한다.
     * 외부 HTTP 호출 동안 DB 커넥션을 점유하지 않도록 메서드 레벨 @Transactional을 두지 않는다.
     */
    @Scheduled(fixedDelay = 30000)
    @SchedulerLock(
            name = "bus-arrival-polling",
            lockAtMostFor = "PT2M",
            lockAtLeastFor = "PT5S"
    )
    public void pollTargetStopsArrivalData() {
        if (!busQueryService.isBusServiceEnabled()) {
            log.trace("DB 설정에 의해 버스 실시간 도착 정보 수집 및 API 호출이 비활성화(OFF)되어 있습니다.");
            return;
        }

        // 운행 시간대(05:00~00:59)에만 수집
        int currentHour = LocalTime.now(clock).getHour();
        if (currentHour >= 1 && currentHour < 5) {
            return;
        }

        List<BusTargetStop> activeStops = busTargetStopRepository.findByIsActiveTrue();
        if (activeStops.isEmpty()) {
            return;
        }

        Map<String, String> routeNoMap = loadRouteNoMap();
        int startIndex = 0;

        // 서킷 OPEN 상태에서는 대표 정류장 1개만 프로브해 복구 여부를 확인한다.
        if (circuitBreaker.isOpen()) {
            BusTargetStop probeStop = activeStops.get(0);
            List<BusArrivalItemDto> probeArrivals;
            try {
                probeArrivals = busApiService.fetchBusArrivals(probeStop.getBstopId(), routeNoMap);
            } catch (Exception e) {
                circuitBreaker.recordFailure();
                log.warn("버스 API 서킷 OPEN 유지 - 대표 정류장({}) 프로브 예외 발생, 나머지 {}개 정류장 수집 건너뜀",
                        probeStop.getBstopId(), Math.max(0, activeStops.size() - 1), e);
                return;
            }

            if (probeArrivals == null) {
                circuitBreaker.recordFailure();
                log.warn("버스 API 서킷 OPEN 유지 - 대표 정류장({}) 프로브 실패, 나머지 {}개 정류장 수집 건너뜀",
                        probeStop.getBstopId(), Math.max(0, activeStops.size() - 1));
                return;
            }

            circuitBreaker.recordSuccess();
            log.info("버스 API 서킷 CLOSED 복구 - 대표 정류장({}) 프로브 성공, 전체 수집 재개", probeStop.getBstopId());
            try {
                processStopSuccess(probeStop, probeArrivals);
            } catch (Exception e) {
                log.error("대표 정류장({}) 복구 직후 후처리(캐시/이력 저장) 실패 - 나머지 정류장 수집은 계속 진행합니다.",
                        probeStop.getBstopId(), e);
            }
            startIndex = 1;
        }

        log.debug("30초 주기 버스 도착 정보 수집 시작 (대상 정류장 수: {})", activeStops.size());

        for (int i = startIndex; i < activeStops.size(); i++) {
            BusTargetStop stop = activeStops.get(i);
            if (i > 0) {
                try {
                    Thread.sleep(INTER_STOP_DELAY_MS);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }

            List<BusArrivalItemDto> rawArrivals;
            try {
                rawArrivals = busApiService.fetchBusArrivals(stop.getBstopId(), routeNoMap);
            } catch (Exception e) {
                boolean opened = circuitBreaker.recordFailure();
                log.error("정류장({}) 공공데이터 API 호출 중 예외 발생 (연속 실패: {}, 서킷 OPEN: {})",
                        stop.getBstopId(), circuitBreaker.getConsecutiveFailures(), opened, e);
                if (opened) {
                    break;
                }
                continue;
            }

            if (rawArrivals == null) {
                boolean opened = circuitBreaker.recordFailure();
                log.warn("정류장({}) 공공데이터 API 장애/미응답으로 캐시 갱신을 스킵합니다 (연속 실패: {}, 서킷 OPEN: {})",
                        stop.getBstopId(), circuitBreaker.getConsecutiveFailures(), opened);
                if (opened) {
                    log.warn("버스 API 연속 실패 임계치 도달로 서킷 OPEN 전환 - 나머지 {}개 정류장 호출 중단",
                            activeStops.size() - i - 1);
                    break;
                }
                continue;
            }

            circuitBreaker.recordSuccess();
            try {
                processStopSuccess(stop, rawArrivals);
            } catch (Exception e) {
                log.error("정류장({}) 도착 정보 후처리(캐시/이력 저장) 실패", stop.getBstopId(), e);
            }
        }
    }

    private void processStopSuccess(BusTargetStop stop, List<BusArrivalItemDto> rawArrivals) {
        // 정상 수집 시에만 기점 미수신 노선에 대한 과거 기록 기반 추정치를 보강한다.
        List<BusArrivalItemDto> finalArrivals = busEstimationService.augmentWithEstimatedArrivals(stop.getBstopId(), rawArrivals);

        BusArrivalCacheSnapshot snapshot = BusArrivalCacheSnapshot.builder()
                .updatedAt(clock.millis())
                .items(finalArrivals)
                .build();

        try {
            String snapshotJson = objectMapper.writeValueAsString(snapshot);
            redisService.storeValueWithExpire(
                    BusArrivalCacheSnapshot.KEY_PREFIX + stop.getBstopId(),
                    snapshotJson,
                    SNAPSHOT_TTL_SECONDS,
                    TimeUnit.SECONDS
            );

            // 롤링 배포 중 구버전 인스턴스 호환용 배열 캐시 병행 저장
            String legacyJson = objectMapper.writeValueAsString(finalArrivals);
            redisService.storeValueWithExpire(
                    "bus_realtime:" + stop.getBstopId(),
                    legacyJson,
                    LEGACY_CACHE_TTL_SECONDS,
                    TimeUnit.SECONDS
            );
        } catch (Exception ex) {
            log.error("Redis 캐싱 실패 - bstopId: {}", stop.getBstopId(), ex);
        }

        busHistoryPersistenceService.saveArrivingHistories(stop, rawArrivals);
    }

    private Map<String, String> loadRouteNoMap() {
        List<BusRouteSection> sections = busRouteSectionRepository.findAll();
        if (sections == null || sections.isEmpty()) {
            return Map.of();
        }
        return sections.stream()
                .filter(s -> s.getRouteId() != null && !s.getRouteId().isBlank()
                        && s.getRouteNo() != null && !s.getRouteNo().isBlank())
                .collect(Collectors.toMap(
                        BusRouteSection::getRouteId,
                        BusRouteSection::getRouteNo,
                        (existing, replacement) -> existing
                ));
    }

    /**
     * 매일 새벽 4시, 4주(28일) 경과한 과거 버스 도착 기록 정리
     */
    @Scheduled(cron = "0 0 4 * * *")
    @SchedulerLock(
            name = "bus-history-cleanup",
            lockAtMostFor = "PT10M",
            lockAtLeastFor = "PT1M"
    )
    @Transactional
    public void cleanupOldArrivalHistory() {
        LocalDateTime cutoffDate = LocalDateTime.now(clock).minusWeeks(4);
        int deletedCount = busArrivalHistoryRepository.deleteByCreateDateBefore(cutoffDate);
        log.info("4주(28일) 초과 과거 버스 도착 기록 {}건 삭제 완료", deletedCount);
    }
}
