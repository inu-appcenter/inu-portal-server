package kr.inuappcenterportal.inuportal.domain.bus.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * Redis에 저장되는 정류장별 실시간 버스 도착 정보 스냅샷.
 * 마지막 정상 수집 시각(updatedAt)을 함께 보관해 신선도 판별과 장애(503) 전환에 사용한다.
 */
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BusArrivalCacheSnapshot {
    public static final String KEY_PREFIX = "bus_realtime:snapshot:";

    private long updatedAt;
    private List<BusArrivalItemDto> items;
}
