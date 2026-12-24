package kr.inuappcenterportal.inuportal.domain.bus.service;

import kr.inuappcenterportal.inuportal.domain.bus.dto.BusArrivalItemDto;
import kr.inuappcenterportal.inuportal.domain.bus.entity.BusArrivalHistory;
import kr.inuappcenterportal.inuportal.domain.bus.entity.BusTargetStop;
import kr.inuappcenterportal.inuportal.domain.bus.repository.BusArrivalHistoryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 정류장 단위 버스 도착 이력 저장 전용 서비스.
 * 외부 HTTP 호출이 끝난 뒤 짧은 트랜잭션으로만 DB 커넥션을 점유한다.
 */
@Service
@RequiredArgsConstructor
public class BusHistoryPersistenceService {

    private final BusArrivalHistoryRepository busArrivalHistoryRepository;
    private final Clock clock;

    @Transactional
    public void saveArrivingHistories(BusTargetStop stop, List<BusArrivalItemDto> rawArrivals) {
        if (stop == null || rawArrivals == null || rawArrivals.isEmpty()) {
            return;
        }

        LocalDateTime sevenMinutesAgo = LocalDateTime.now(clock).minusMinutes(7);

        for (BusArrivalItemDto arrival : rawArrivals) {
            Integer estimateTime = parseIntegerSafe(arrival.getArrivalEstimateTime());
            Integer restStops = parseIntegerSafe(arrival.getRestStopCount());

            // 실제 해당 정류소에 "도착(도착 임박/1정거장 전 이하)"한 이벤트만 수집
            boolean isArriving = (restStops != null && restStops <= 1)
                    || (estimateTime != null && estimateTime <= 90);

            if (!isArriving) {
                continue;
            }

            String busNumPlate = arrival.getBusNumPlate();
            String routeId = arrival.getRouteId();

            // 최근 7분 이내에 동일 정류장/노선/차량의 도착 기록이 이미 있으면 중복 저장 방지
            if (busNumPlate != null && !busNumPlate.isBlank()) {
                boolean existsRecent = busArrivalHistoryRepository
                        .existsByBstopIdAndRouteIdAndBusNumPlateAndCreateDateAfter(
                                stop.getBstopId(), routeId, busNumPlate, sevenMinutesAgo);
                if (existsRecent) {
                    continue;
                }
            }

            BusArrivalHistory history = BusArrivalHistory.builder()
                    .bstopId(stop.getBstopId())
                    .bstopName(stop.getBstopName())
                    .routeId(routeId)
                    .routeNo(arrival.getRouteNo())
                    .busId(arrival.getBusId())
                    .busNumPlate(busNumPlate)
                    .arrivalEstimateTime(estimateTime)
                    .restStopCount(restStops)
                    .congestion(arrival.getCongestion())
                    .build();

            busArrivalHistoryRepository.save(history);
        }
    }

    private Integer parseIntegerSafe(String val) {
        if (val == null || val.isBlank()) {
            return null;
        }
        try {
            return Integer.parseInt(val);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
