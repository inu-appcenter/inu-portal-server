package kr.inuappcenterportal.inuportal.domain.bus.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import kr.inuappcenterportal.inuportal.domain.bus.dto.BusArrivalCacheSnapshot;
import kr.inuappcenterportal.inuportal.domain.bus.dto.BusArrivalItemDto;
import kr.inuappcenterportal.inuportal.domain.bus.entity.BusTargetStop;
import kr.inuappcenterportal.inuportal.domain.bus.repository.BusArrivalHistoryRepository;
import kr.inuappcenterportal.inuportal.domain.bus.repository.BusRouteSectionRepository;
import kr.inuappcenterportal.inuportal.domain.bus.repository.BusTargetStopRepository;
import kr.inuappcenterportal.inuportal.global.service.RedisService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class BusSchedulerCircuitBreakerTest {

    private static final Instant DAY_INSTANT = Instant.parse("2026-11-10T05:00:00Z");

    @Mock
    private BusApiService busApiService;
    @Mock
    private BusTargetStopRepository busTargetStopRepository;
    @Mock
    private BusArrivalHistoryRepository busArrivalHistoryRepository;
    @Mock
    private BusRouteSectionRepository busRouteSectionRepository;
    @Mock
    private RedisService redisService;
    @Mock
    private BusQueryService busQueryService;
    @Mock
    private BusEstimationService busEstimationService;
    @Mock
    private BusHistoryPersistenceService busHistoryPersistenceService;

    @Spy
    private BusApiCircuitBreaker circuitBreaker = new BusApiCircuitBreaker();
    @Spy
    private ObjectMapper objectMapper = new ObjectMapper();
    @Spy
    private Clock clock = Clock.fixed(DAY_INSTANT, ZoneId.of("Asia/Seoul"));

    @InjectMocks
    private BusScheduler busScheduler;

    private List<BusTargetStop> sampleStops() {
        return List.of(
                BusTargetStop.builder().bstopId("S1").bstopName("정류장1").isActive(true).build(),
                BusTargetStop.builder().bstopId("S2").bstopName("정류장2").isActive(true).build(),
                BusTargetStop.builder().bstopId("S3").bstopName("정류장3").isActive(true).build()
        );
    }

    @Test
    @DisplayName("연속 2회 실패 시 서킷이 OPEN되고 나머지 정류장 호출 및 추정치 보강/캐시 덮어쓰기를 중단한다")
    void opensCircuitAfterTwoConsecutiveFailuresAndSkipsRemainingStops() {
        given(busQueryService.isBusServiceEnabled()).willReturn(true);
        given(busTargetStopRepository.findByIsActiveTrue()).willReturn(sampleStops());
        given(busRouteSectionRepository.findAll()).willReturn(List.of());
        given(busApiService.fetchBusArrivals(anyString(), anyMap())).willReturn(null);

        busScheduler.pollTargetStopsArrivalData();

        assertThat(circuitBreaker.isOpen()).isTrue();
        verify(busApiService, times(1)).fetchBusArrivals(eq("S1"), anyMap());
        verify(busApiService, times(1)).fetchBusArrivals(eq("S2"), anyMap());
        verify(busApiService, never()).fetchBusArrivals(eq("S3"), anyMap());
        verify(busEstimationService, never()).augmentWithEstimatedArrivals(anyString(), anyList());
        verify(redisService, never()).storeValueWithExpire(anyString(), anyString(), anyLong(), any(TimeUnit.class));
        verify(busHistoryPersistenceService, never()).saveArrivingHistories(any(), anyList());
    }

    @Test
    @DisplayName("서킷 OPEN 상태에서 프로브가 실패하거나 예외가 나면 대표 정류장 1개만 호출하고 OPEN을 유지한다")
    void openCircuitProbesOnlyFirstStopOnFailureOrException() {
        circuitBreaker.recordFailure();
        circuitBreaker.recordFailure();
        assertThat(circuitBreaker.isOpen()).isTrue();

        given(busQueryService.isBusServiceEnabled()).willReturn(true);
        given(busTargetStopRepository.findByIsActiveTrue()).willReturn(sampleStops());
        given(busRouteSectionRepository.findAll()).willReturn(List.of());
        given(busApiService.fetchBusArrivals(eq("S1"), anyMap())).willThrow(new RuntimeException("probe boom"));

        busScheduler.pollTargetStopsArrivalData();

        assertThat(circuitBreaker.isOpen()).isTrue();
        verify(busApiService, times(1)).fetchBusArrivals(eq("S1"), anyMap());
        verify(busApiService, never()).fetchBusArrivals(eq("S2"), anyMap());
        verify(busApiService, never()).fetchBusArrivals(eq("S3"), anyMap());
    }

    @Test
    @DisplayName("서킷 OPEN 상태에서 대표 정류장 프로브 성공 시 CLOSED로 복귀하고 전체 정류장을 수집·캐싱한다")
    void openCircuitRecoversAndCollectsAllStopsWhenProbeSucceeds() {
        circuitBreaker.recordFailure();
        circuitBreaker.recordFailure();
        assertThat(circuitBreaker.isOpen()).isTrue();

        BusArrivalItemDto item = BusArrivalItemDto.builder().bstopId("S1").routeId("R1").routeNo("8").build();

        given(busQueryService.isBusServiceEnabled()).willReturn(true);
        given(busTargetStopRepository.findByIsActiveTrue()).willReturn(sampleStops());
        given(busRouteSectionRepository.findAll()).willReturn(List.of());
        given(busApiService.fetchBusArrivals(anyString(), anyMap())).willReturn(List.of(item));
        given(busEstimationService.augmentWithEstimatedArrivals(anyString(), anyList())).willAnswer(inv -> inv.getArgument(1));

        busScheduler.pollTargetStopsArrivalData();

        assertThat(circuitBreaker.isOpen()).isFalse();
        verify(busApiService, times(1)).fetchBusArrivals(eq("S1"), anyMap());
        verify(busApiService, times(1)).fetchBusArrivals(eq("S2"), anyMap());
        verify(busApiService, times(1)).fetchBusArrivals(eq("S3"), anyMap());
        verify(redisService, times(3)).storeValueWithExpire(
                startsWith(BusArrivalCacheSnapshot.KEY_PREFIX),
                anyString(),
                eq(300L),
                eq(TimeUnit.SECONDS)
        );
        verify(busHistoryPersistenceService, times(3)).saveArrivingHistories(any(), anyList());
    }

    @Test
    @DisplayName("1회 실패 후 성공하면 연속 실패 카운터가 초기화되고 서킷은 CLOSED를 유지한다")
    void resetsFailureCounterAfterSingleFailureFollowedBySuccess() {
        BusArrivalItemDto item = BusArrivalItemDto.builder().bstopId("S2").routeId("R1").routeNo("8").build();

        given(busQueryService.isBusServiceEnabled()).willReturn(true);
        given(busTargetStopRepository.findByIsActiveTrue()).willReturn(sampleStops());
        given(busRouteSectionRepository.findAll()).willReturn(List.of());
        given(busApiService.fetchBusArrivals(eq("S1"), anyMap())).willReturn(null);
        given(busApiService.fetchBusArrivals(eq("S2"), anyMap())).willReturn(List.of(item));
        given(busApiService.fetchBusArrivals(eq("S3"), anyMap())).willReturn(List.of(item));
        given(busEstimationService.augmentWithEstimatedArrivals(anyString(), anyList())).willAnswer(inv -> inv.getArgument(1));

        busScheduler.pollTargetStopsArrivalData();

        assertThat(circuitBreaker.isOpen()).isFalse();
        assertThat(circuitBreaker.getConsecutiveFailures()).isZero();
        verify(busApiService, times(1)).fetchBusArrivals(eq("S3"), anyMap());
    }

    @Test
    @DisplayName("API 호출 중 예기치 않은 예외가 발생해도 서킷 실패로 집계된다")
    void countsUnexpectedApiExceptionAsCircuitFailure() {
        given(busQueryService.isBusServiceEnabled()).willReturn(true);
        given(busTargetStopRepository.findByIsActiveTrue()).willReturn(sampleStops());
        given(busRouteSectionRepository.findAll()).willReturn(List.of());
        given(busApiService.fetchBusArrivals(eq("S1"), anyMap())).willThrow(new RuntimeException("boom"));
        given(busApiService.fetchBusArrivals(eq("S2"), anyMap())).willThrow(new RuntimeException("boom"));

        busScheduler.pollTargetStopsArrivalData();

        assertThat(circuitBreaker.isOpen()).isTrue();
        verify(busApiService, never()).fetchBusArrivals(eq("S3"), anyMap());
    }

    @Test
    @DisplayName("심야 시간대(01:00~04:59) 또는 서비스 OFF 시 수집을 수행하지 않는다")
    void skipsPollingDuringNightOrWhenDisabled() {
        given(busQueryService.isBusServiceEnabled()).willReturn(false);
        busScheduler.pollTargetStopsArrivalData();
        verify(busApiService, never()).fetchBusArrivals(anyString(), anyMap());

        Clock nightClock = Clock.fixed(Instant.parse("2026-11-09T18:00:00Z"), ZoneId.of("Asia/Seoul"));
        ReflectionTestUtils.setField(busScheduler, "clock", nightClock);
        given(busQueryService.isBusServiceEnabled()).willReturn(true);
        busScheduler.pollTargetStopsArrivalData();
        verify(busApiService, never()).fetchBusArrivals(anyString(), anyMap());
    }
}
