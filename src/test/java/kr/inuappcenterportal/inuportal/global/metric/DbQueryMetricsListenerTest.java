package kr.inuappcenterportal.inuportal.global.metric;

import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.prometheus.PrometheusConfig;
import io.micrometer.prometheus.PrometheusMeterRegistry;
import net.ttddyy.dsproxy.ExecutionInfo;
import net.ttddyy.dsproxy.QueryInfo;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.servlet.HandlerMapping;

import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class DbQueryMetricsListenerTest {

    private SimpleMeterRegistry registry;
    private DbQueryMetricsListener listener;

    @BeforeEach
    void setUp() {
        registry = new SimpleMeterRegistry();
        listener = new DbQueryMetricsListener(registry);
    }

    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    @DisplayName("요청 밖(스케줄러·비동기)에서 실행된 쿼리는 http_path=none")
    void noRequest() {
        execute("select * from member", 5);

        assertThat(timer("none", "SELECT").count()).isEqualTo(1);
    }

    @Test
    @DisplayName("컨트롤러까지 온 요청은 URL 패턴을 http_path로 쓴다")
    void matchedPattern() {
        MockHttpServletRequest request = bindRequest();
        request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/api/posts/{postId}");

        execute("select * from post where id=?", 5);

        assertThat(timer("/api/posts/{postId}", "SELECT").count()).isEqualTo(1);
    }

    @Test
    @DisplayName("URL 매칭 전(필터 단계) 쿼리는 UNKNOWN")
    void beforeHandlerMapping() {
        bindRequest();

        execute("select * from member", 5);

        assertThat(timer("UNKNOWN", "SELECT").count()).isEqualTo(1);
    }

    @Test
    @DisplayName("인증 필터의 회원 조회는 auth로 따로 묶고, 끝나면 원래 경로로 돌아온다")
    void authPhase() {
        MockHttpServletRequest request = bindRequest();
        request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/api/members");

        DbQueryPhase.runAsAuth(() -> {
            execute("select * from member where id=?", 5);
            return null;
        });
        execute("select * from member where id=?", 5);

        assertThat(timer("auth", "SELECT").count()).isEqualTo(1);
        assertThat(timer("/api/members", "SELECT").count()).isEqualTo(1);
    }

    @Test
    @DisplayName("Hibernate 주석이 앞에 붙어도 SQL 종류를 맞게 판단한다")
    void sqlType() {
        execute("/* <criteria> */ select m1_0.id from member m1_0", 1);
        execute("insert into post (title) values (?)", 1);
        execute("update post set title=? where id=?", 1);
        execute("delete from scrap where member_id=?", 1);
        execute("call some_procedure()", 1);

        assertThat(timer("none", "SELECT").count()).isEqualTo(1);
        assertThat(timer("none", "INSERT").count()).isEqualTo(1);
        assertThat(timer("none", "UPDATE").count()).isEqualTo(1);
        assertThat(timer("none", "DELETE").count()).isEqualTo(1);
        assertThat(timer("none", "OTHER").count()).isEqualTo(1);
    }

    @Test
    @DisplayName("배치 실행은 쿼리마다 기록하고 실행 시간을 나눠 담는다")
    void batch() {
        ExecutionInfo info = new ExecutionInfo();
        info.setElapsedTime(10);
        listener.afterQuery(info, List.of(
                new QueryInfo("insert into keyword (member_id) values (?)"),
                new QueryInfo("insert into keyword (member_id) values (?)")));

        Timer timer = timer("none", "INSERT");
        assertThat(timer.count()).isEqualTo(2);
        assertThat(timer.totalTime(TimeUnit.MILLISECONDS)).isEqualTo(10.0);
    }

    @Test
    @DisplayName("Prometheus에는 대시보드가 조회하는 db_query_seconds_count / _sum 이름으로 나간다")
    void prometheusName() {
        PrometheusMeterRegistry prometheus = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
        DbQueryMetricsListener prometheusListener = new DbQueryMetricsListener(prometheus);
        ExecutionInfo info = new ExecutionInfo();
        info.setElapsedTime(3);
        prometheusListener.afterQuery(info, List.of(new QueryInfo("select 1")));

        String scrape = prometheus.scrape();
        assertThat(scrape).contains("db_query_seconds_count{http_path=\"none\",sql_type=\"SELECT\",}");
        assertThat(scrape).contains("db_query_seconds_sum{http_path=\"none\",sql_type=\"SELECT\",}");
        assertThat(scrape).doesNotContain("db_query_seconds_bucket");
    }

    private void execute(String sql, long elapsedMillis) {
        ExecutionInfo info = new ExecutionInfo();
        info.setElapsedTime(elapsedMillis);
        listener.afterQuery(info, List.of(new QueryInfo(sql)));
    }

    private MockHttpServletRequest bindRequest() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        return request;
    }

    private Timer timer(String httpPath, String sqlType) {
        Timer timer = registry.find("db.query").tag("http_path", httpPath).tag("sql_type", sqlType).timer();
        assertThat(timer).as("db.query{http_path=%s, sql_type=%s}", httpPath, sqlType).isNotNull();
        return timer;
    }
}
