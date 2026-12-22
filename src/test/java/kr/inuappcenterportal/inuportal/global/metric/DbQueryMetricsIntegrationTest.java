package kr.inuappcenterportal.inuportal.global.metric;

import com.google.firebase.messaging.FirebaseMessaging;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import kr.inuappcenterportal.inuportal.domain.cafeteria.service.CafeteriaService;
import kr.inuappcenterportal.inuportal.domain.member.dto.TokenDto;
import kr.inuappcenterportal.inuportal.domain.member.model.Member;
import kr.inuappcenterportal.inuportal.domain.member.repository.MemberRepository;
import kr.inuappcenterportal.inuportal.domain.member.repository.SchoolLoginRepository;
import kr.inuappcenterportal.inuportal.domain.member.service.MemberService;
import kr.inuappcenterportal.inuportal.domain.notice.service.NoticeService;
import kr.inuappcenterportal.inuportal.domain.schedule.service.ScheduleService;
import kr.inuappcenterportal.inuportal.domain.weather.service.WeatherService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.core.env.Environment;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 앱 전체를 띄워 datasource-proxy가 실제로 DataSource를 감싸고 db.query를 기록하는지 확인한다. (#554)
 * MockBean 구성을 MemberTest와 같게 두어 스프링 컨텍스트를 재사용한다.
 * @Transactional을 걸지 않는다: 테스트 트랜잭션 안이면 인증 필터의 회원 조회가 1차 캐시에서 끝나 쿼리가 나가지 않는다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class DbQueryMetricsIntegrationTest {

    @MockBean
    WeatherService weatherService;
    @MockBean
    ScheduleService scheduleService;
    @MockBean
    NoticeService noticeService;
    @MockBean
    CafeteriaService cafeteriaService;
    @MockBean
    SchoolLoginRepository schoolLoginRepository;
    @MockBean
    FirebaseMessaging firebaseMessaging;

    @Autowired
    MockMvc mockMvc;
    @Autowired
    MeterRegistry meterRegistry;
    @Autowired
    MemberRepository memberRepository;
    @Autowired
    MemberService memberService;
    @Autowired
    Environment environment;

    private Member member;

    @AfterEach
    void tearDown() {
        if (member != null) {
            memberRepository.deleteById(member.getId());
        }
    }

    @Test
    @DisplayName("로그인한 요청은 인증 필터의 회원 조회가 auth로, 컨트롤러 쿼리가 URL 패턴으로 기록된다")
    void recordsAuthAndControllerQueries() throws Exception {
        member = memberRepository.save(Member.builder().studentId("209955401").roles(List.of("ROLE_USER")).build());
        TokenDto token = memberService.login(member);
        double authBefore = count("auth");
        double pathBefore = count("/api/members");

        mockMvc.perform(get("/api/members").header("Auth", token.getAccessToken()))
                .andExpect(status().isOk());

        assertThat(count("auth")).isGreaterThan(authBefore);
        assertThat(count("/api/members")).isGreaterThan(pathBefore);
    }

    @Test
    @DisplayName("datasource-proxy 설정 파일이 로드된다 (Oracle 제외, SQL 로그 끔)")
    void loadsDecoratorProperties() {
        assertThat(environment.getProperty("decorator.datasource.exclude-beans")).isEqualTo("oracleDataSource");
        assertThat(environment.getProperty("decorator.datasource.datasource-proxy.query.enable-logging")).isEqualTo("false");
    }

    private double count(String httpPath) {
        return meterRegistry.find("db.query").tag("http_path", httpPath).tag("sql_type", "SELECT")
                .timers().stream().mapToDouble(Timer::count).sum();
    }
}
