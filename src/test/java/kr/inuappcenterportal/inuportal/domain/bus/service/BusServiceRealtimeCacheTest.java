package kr.inuappcenterportal.inuportal.domain.bus.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import kr.inuappcenterportal.inuportal.domain.bus.dto.BusArrivalCacheSnapshot;
import kr.inuappcenterportal.inuportal.domain.bus.dto.BusArrivalItemDto;
import kr.inuappcenterportal.inuportal.domain.bus.dto.BusRouteSectionResponseDto;
import kr.inuappcenterportal.inuportal.domain.bus.entity.BusRouteSection;
import kr.inuappcenterportal.inuportal.domain.bus.entity.BusServiceConfig;
import kr.inuappcenterportal.inuportal.domain.bus.repository.BusArrivalHistoryRepository;
import kr.inuappcenterportal.inuportal.domain.bus.repository.BusRouteSectionRepository;
import kr.inuappcenterportal.inuportal.domain.bus.repository.BusServiceConfigRepository;
import kr.inuappcenterportal.inuportal.domain.bus.repository.BusStopAliasRepository;
import kr.inuappcenterportal.inuportal.domain.bus.repository.BusTargetStopRepository;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyErrorCode;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyException;
import kr.inuappcenterportal.inuportal.global.service.RedisService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class BusServiceRealtimeCacheTest {

    // 2026-11-10 14:00:00 KST (낮 운행 시간대)
    private static final Instant DAY_INSTANT = Instant.parse("2026-11-10T05:00:00Z");
    // 2026-11-10 03:00:00 KST (심야 미수집 시간대)
    private static final Instant NIGHT_INSTANT = Instant.parse("2026-11-09T18:00:00Z");

    @Mock
    private BusApiService busApiService;
    @Mock
    private BusArrivalHistoryRepository busArrivalHistoryRepository;
    @Mock
    private BusRouteSectionRepository busRouteSectionRepository;
    @Mock
    private BusTargetStopRepository busTargetStopRepository;
    @Mock
    private BusStopAliasRepository busStopAliasRepository;
    @Mock
    private BusServiceConfigRepository busServiceConfigRepository;
    @Mock
    private RedisService redisService;

    @Spy
    private ObjectMapper objectMapper = new ObjectMapper();

    @Spy
    private Clock clock = Clock.fixed(DAY_INSTANT, ZoneId.of("Asia/Seoul"));

    @InjectMocks
    private BusService busService;

    @Test
    @DisplayName("60초 이내 정상 스냅샷은 외부 API 호출 없이 즉시 반환된다")
    void returnsFreshSnapshotWithoutExternalApiCall() throws Exception {
        String bstopId = "164000395";
        BusArrivalItemDto item = BusArrivalItemDto.builder()
                .bstopId(bstopId)
                .routeId("165000012")
                .routeNo("8")
                .arrivalEstimateTime("180")
                .build();
        BusArrivalCacheSnapshot snapshot = BusArrivalCacheSnapshot.builder()
                .updatedAt(DAY_INSTANT.toEpochMilli() - 60_000L) // 정확히 60초
                .items(List.of(item))
                .build();

        String snapshotJson = objectMapper.writeValueAsString(snapshot);
        given(busServiceConfigRepository.findByConfigKey("BUS_SERVICE_STATUS")).willReturn(Optional.empty());
        given(redisService.getValue(BusService.REALTIME_SNAPSHOT_KEY_PREFIX + bstopId))
                .willReturn(snapshotJson);

        List<BusArrivalItemDto> result = busService.getRealtimeArrivals(bstopId);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getRouteNo()).isEqualTo("8");
        verifyNoInteractions(busApiService);
    }

    @Test
    @DisplayName("60초 초과 스냅샷은 503(BUS_ARRIVAL_UNAVAILABLE) 예외를 던지고 외부 API를 호출하지 않는다")
    void throws503WhenSnapshotIsStale() throws Exception {
        String bstopId = "164000395";
        BusArrivalCacheSnapshot snapshot = BusArrivalCacheSnapshot.builder()
                .updatedAt(DAY_INSTANT.toEpochMilli() - 61_000L) // 61초 경과
                .items(List.of())
                .build();

        String snapshotJson = objectMapper.writeValueAsString(snapshot);
        given(busServiceConfigRepository.findByConfigKey("BUS_SERVICE_STATUS")).willReturn(Optional.empty());
        given(redisService.getValue(BusService.REALTIME_SNAPSHOT_KEY_PREFIX + bstopId))
                .willReturn(snapshotJson);

        assertThatThrownBy(() -> busService.getRealtimeArrivals(bstopId))
                .isInstanceOf(MyException.class)
                .extracting("errorCode")
                .isEqualTo(MyErrorCode.BUS_ARRIVAL_UNAVAILABLE);
        verifyNoInteractions(busApiService);
    }

    @Test
    @DisplayName("캐시 미스 시 503 예외를 던지고 외부 API를 호출하지 않는다")
    void throws503WhenCacheMiss() {
        given(busServiceConfigRepository.findByConfigKey("BUS_SERVICE_STATUS")).willReturn(Optional.empty());
        given(redisService.getValue(anyString())).willReturn(null);

        assertThatThrownBy(() -> busService.getRealtimeArrivals("164000395"))
                .isInstanceOf(MyException.class)
                .extracting("errorCode")
                .isEqualTo(MyErrorCode.BUS_ARRIVAL_UNAVAILABLE);
        verifyNoInteractions(busApiService);
    }

    @Test
    @DisplayName("Redis 예외 발생 시 503 예외를 던지고 외부 API를 호출하지 않는다")
    void throws503WhenRedisFails() {
        given(busServiceConfigRepository.findByConfigKey("BUS_SERVICE_STATUS")).willReturn(Optional.empty());
        given(redisService.getValue(anyString())).willThrow(new RuntimeException("Redis connection failed"));

        assertThatThrownBy(() -> busService.getRealtimeArrivals("164000395"))
                .isInstanceOf(MyException.class)
                .extracting("errorCode")
                .isEqualTo(MyErrorCode.BUS_ARRIVAL_UNAVAILABLE);
        verifyNoInteractions(busApiService);
    }

    @Test
    @DisplayName("버스 서비스 OFF 설정 시 503 예외를 던진다")
    void throws503WhenServiceDisabled() {
        BusServiceConfig offConfig = BusServiceConfig.builder()
                .configKey("BUS_SERVICE_STATUS")
                .configValue("false")
                .build();
        given(busServiceConfigRepository.findByConfigKey("BUS_SERVICE_STATUS")).willReturn(Optional.of(offConfig));

        assertThatThrownBy(() -> busService.getRealtimeArrivals("164000395"))
                .isInstanceOf(MyException.class)
                .extracting("errorCode")
                .isEqualTo(MyErrorCode.BUS_ARRIVAL_UNAVAILABLE);
        verifyNoInteractions(busApiService, redisService);
    }

    @Test
    @DisplayName("심야 시간대(01:00~04:59)에는 장애가 아니므로 빈 목록(200 OK)을 반환한다")
    void returnsEmptyListDuringNightHours() {
        Clock nightClock = Clock.fixed(NIGHT_INSTANT, ZoneId.of("Asia/Seoul"));
        org.springframework.test.util.ReflectionTestUtils.setField(busService, "clock", nightClock);
        given(busServiceConfigRepository.findByConfigKey("BUS_SERVICE_STATUS")).willReturn(Optional.empty());

        List<BusArrivalItemDto> result = busService.getRealtimeArrivals("164000395");

        assertThat(result).isEmpty();
        verifyNoInteractions(busApiService, redisService);
    }

    @Test
    @DisplayName("다중 정류장 요청 중 하나라도 만료되면 전체 503 예외를 전파한다")
    void throws503WhenAnyStopInMultiQueryIsStale() throws Exception {
        BusArrivalCacheSnapshot fresh = BusArrivalCacheSnapshot.builder()
                .updatedAt(DAY_INSTANT.toEpochMilli() - 10_000L)
                .items(List.of())
                .build();
        BusArrivalCacheSnapshot stale = BusArrivalCacheSnapshot.builder()
                .updatedAt(DAY_INSTANT.toEpochMilli() - 65_000L)
                .items(List.of())
                .build();

        String freshJson = objectMapper.writeValueAsString(fresh);
        String staleJson = objectMapper.writeValueAsString(stale);
        given(busServiceConfigRepository.findByConfigKey("BUS_SERVICE_STATUS")).willReturn(Optional.empty());
        given(redisService.getValue(BusService.REALTIME_SNAPSHOT_KEY_PREFIX + "164000395"))
                .willReturn(freshJson);
        given(redisService.getValue(BusService.REALTIME_SNAPSHOT_KEY_PREFIX + "164000396"))
                .willReturn(staleJson);

        assertThatThrownBy(() -> busService.getRealtimeArrivals("164000395, 164000396"))
                .isInstanceOf(MyException.class)
                .extracting("errorCode")
                .isEqualTo(MyErrorCode.BUS_ARRIVAL_UNAVAILABLE);
        verifyNoInteractions(busApiService);
    }

    @Test
    @DisplayName("getRouteSections 호출 시 busNotice가 비어 있어도 외부 API나 이력 DB를 호출하지 않는다")
    void getRouteSectionsDoesNotCallExternalApiOrHistory() {
        BusRouteSection section = BusRouteSection.builder()
                .routeId("165000012")
                .routeNo("8")
                .startBstopId("164000395")
                .startBstopName("인천대입구역 2번출구")
                .category("go-school")
                .tabName("인입런")
                .busNotice(null)
                .build();

        given(busRouteSectionRepository.findByCategory("go-school")).willReturn(List.of(section));
        given(busStopAliasRepository.findByBstopId("164000395")).willReturn(Optional.empty());
        given(busTargetStopRepository.findByBstopId("164000395")).willReturn(Optional.empty());

        List<BusRouteSectionResponseDto> result = busService.getRouteSections("go-school");

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getBusNotice()).isNull();
        verifyNoInteractions(busApiService, busArrivalHistoryRepository);
    }

    @Test
    @DisplayName("손상된 JSON 스냅샷 역직렬화 실패 시 503 예외를 던진다")
    void throws503WhenSnapshotJsonIsCorrupted() {
        given(busServiceConfigRepository.findByConfigKey("BUS_SERVICE_STATUS")).willReturn(Optional.empty());
        given(redisService.getValue(BusService.REALTIME_SNAPSHOT_KEY_PREFIX + "164000395"))
                .willReturn("{invalid-json");

        assertThatThrownBy(() -> busService.getRealtimeArrivals("164000395"))
                .isInstanceOf(MyException.class)
                .extracting("errorCode")
                .isEqualTo(MyErrorCode.BUS_ARRIVAL_UNAVAILABLE);
        verifyNoInteractions(busApiService);
    }

    @Test
    @DisplayName("공백 캐시 문자열 또는 updatedAt==0 스냅샷은 503 예외를 던진다")
    void throws503WhenSnapshotBlankOrZeroUpdatedAt() throws Exception {
        given(busServiceConfigRepository.findByConfigKey("BUS_SERVICE_STATUS")).willReturn(Optional.empty());
        given(redisService.getValue(BusService.REALTIME_SNAPSHOT_KEY_PREFIX + "164000395"))
                .willReturn("   ");

        assertThatThrownBy(() -> busService.getRealtimeArrivals("164000395"))
                .isInstanceOf(MyException.class)
                .extracting("errorCode")
                .isEqualTo(MyErrorCode.BUS_ARRIVAL_UNAVAILABLE);

        String zeroJson = objectMapper.writeValueAsString(
                BusArrivalCacheSnapshot.builder().updatedAt(0L).items(List.of()).build()
        );
        given(redisService.getValue(BusService.REALTIME_SNAPSHOT_KEY_PREFIX + "164000395"))
                .willReturn(zeroJson);

        assertThatThrownBy(() -> busService.getRealtimeArrivals("164000395"))
                .isInstanceOf(MyException.class)
                .extracting("errorCode")
                .isEqualTo(MyErrorCode.BUS_ARRIVAL_UNAVAILABLE);
        verifyNoInteractions(busApiService);
    }
}
