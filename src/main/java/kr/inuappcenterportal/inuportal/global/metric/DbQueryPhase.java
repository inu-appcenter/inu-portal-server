package kr.inuappcenterportal.inuportal.global.metric;

import java.util.function.Supplier;

/**
 * URL 패턴이 정해지기 전(필터 단계)에 실행되는 쿼리에 이름을 붙인다.
 * DbQueryMetricsListener가 http_path 태그로 쓴다.
 */
public final class DbQueryPhase {

    public static final String AUTH = "auth";
    private static final ThreadLocal<String> CURRENT = new ThreadLocal<>();

    private DbQueryPhase() {
    }

    /**
     * 인증 필터에서 토큰의 회원을 조회하는 동안 실행된 쿼리를 http_path=auth로 기록한다.
     */
    public static <T> T runAsAuth(Supplier<T> action) {
        String previous = CURRENT.get();
        CURRENT.set(AUTH);
        try {
            return action.get();
        } finally {
            if (previous == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(previous);
            }
        }
    }

    static String current() {
        return CURRENT.get();
    }
}
