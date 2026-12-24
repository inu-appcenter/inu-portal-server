package kr.inuappcenterportal.inuportal.domain.bus.service;

import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 백그라운드 버스 수집기 전용 서킷 브레이커.
 * 한 수집 주기 내 연속 실패가 임계치(2회)에 도달하면 OPEN으로 전환해
 * 나머지 정류장에 대한 불필요한 타임아웃 호출을 즉시 중단한다.
 */
@Component
public class BusApiCircuitBreaker {

    public static final int FAILURE_THRESHOLD = 2;

    private final AtomicBoolean open = new AtomicBoolean(false);
    private final AtomicInteger consecutiveFailures = new AtomicInteger(0);

    public boolean isOpen() {
        return open.get();
    }

    public void recordSuccess() {
        consecutiveFailures.set(0);
        open.set(false);
    }

    /**
     * 실패를 기록하고 현재 서킷 OPEN 여부를 반환한다.
     */
    public boolean recordFailure() {
        int failures = consecutiveFailures.incrementAndGet();
        if (failures >= FAILURE_THRESHOLD) {
            open.set(true);
        }
        return open.get();
    }

    public int getConsecutiveFailures() {
        return consecutiveFailures.get();
    }
}
