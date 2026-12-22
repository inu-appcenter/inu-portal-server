package kr.inuappcenterportal.inuportal.global.metric;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.ttddyy.dsproxy.ExecutionInfo;
import net.ttddyy.dsproxy.QueryInfo;
import net.ttddyy.dsproxy.listener.QueryExecutionListener;
import net.ttddyy.dsproxy.listener.QueryUtils;
import org.springframework.context.annotation.PropertySource;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.servlet.HandlerMapping;

import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * SQL 실행 시간을 db.query Timer로 기록한다. (#554)
 * Grafana 대시보드의 "데이터베이스 쿼리" 행이 db_query_seconds_count / _sum을 조회한다.
 *
 * <p>태그
 * <ul>
 *   <li>http_path: 요청의 URL 패턴. http_server_requests의 uri 라벨과 같은 값이라 요청당 쿼리 수를 나눠 구할 수 있다.
 *       인증 필터의 회원 조회는 auth, 그 밖에 URL 매칭 전(필터 단계)은 UNKNOWN, 요청 밖(스케줄러·비동기)은 none</li>
 *   <li>sql_type: SELECT / INSERT / UPDATE / DELETE / OTHER</li>
 * </ul>
 * 대시보드는 _count, _sum만 쓰므로 히스토그램은 기록하지 않는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@PropertySource("classpath:datasource-proxy.properties")
public class DbQueryMetricsListener implements QueryExecutionListener {

    static final String UNKNOWN_PATH = "UNKNOWN";
    static final String NO_REQUEST_PATH = "none";

    private final MeterRegistry registry;

    @Override
    public void beforeQuery(ExecutionInfo execInfo, List<QueryInfo> queryInfoList) {
    }

    @Override
    public void afterQuery(ExecutionInfo execInfo, List<QueryInfo> queryInfoList) {
        // 메트릭 기록 실패가 실제 쿼리 실행을 깨뜨리면 안 된다.
        try {
            String httpPath = resolveHttpPath();
            // 배치 실행은 여러 쿼리가 한 번에 실행되어 시간이 하나로 나온다. 쿼리 수로 나눠 각각 기록한다.
            long perQueryNanos = TimeUnit.MILLISECONDS.toNanos(execInfo.getElapsedTime())
                    / Math.max(queryInfoList.size(), 1);

            for (QueryInfo queryInfo : queryInfoList) {
                Timer.builder("db.query")   // Prometheus에서는 db_query_seconds_count / _sum
                        .tag("http_path", httpPath)
                        .tag("sql_type", resolveSqlType(queryInfo.getQuery()))
                        .register(registry)
                        .record(perQueryNanos, TimeUnit.NANOSECONDS);
            }
        } catch (RuntimeException e) {
            log.warn("[DbQueryMetrics] 쿼리 메트릭 기록 실패", e);
        }
    }

    String resolveHttpPath() {
        String phase = DbQueryPhase.current();
        if (phase != null) {
            return phase;
        }
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes == null) {
            return NO_REQUEST_PATH;
        }
        Object pattern = attributes.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, RequestAttributes.SCOPE_REQUEST);
        return pattern != null ? pattern.toString() : UNKNOWN_PATH;
    }

    // Hibernate가 붙이는 주석(/* <criteria> */ select ...)을 빼고 첫 단어로 판단한다.
    static String resolveSqlType(String query) {
        if (query == null) {
            return "OTHER";
        }
        return QueryUtils.getQueryType(query).name();
    }
}
