package kr.inuappcenterportal.inuportal.global.config;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class TokenProviderTest {

    @Test
    @DisplayName("init()은 JWT 비밀키 원문을 로그에 출력하지 않으며 토큰 발급·검증이 정상 동작한다")
    void init_doesNotLogSecretAndTokensWork() {
        String rawSecret = "super-sensitive-test-jwt-secret-key-at-least-32-bytes";
        String rawRefreshSecret = "super-sensitive-test-refresh-secret-key-at-least-32-bytes";

        UserDetailsService userDetailsService = mock(UserDetailsService.class);
        TokenProvider tokenProvider = new TokenProvider(userDetailsService);
        ReflectionTestUtils.setField(tokenProvider, "secret", rawSecret);
        ReflectionTestUtils.setField(tokenProvider, "refreshSecret", rawRefreshSecret);

        Logger logger = (Logger) LoggerFactory.getLogger(TokenProvider.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);

        try {
            tokenProvider.init();

            String token = tokenProvider.createToken("42", List.of("ROLE_USER"), LocalDateTime.now());
            assertThat(tokenProvider.validateToken(token)).isTrue();
            assertThat(tokenProvider.getUsername(token)).isEqualTo("42");

            assertThat(appender.list)
                    .extracting(ILoggingEvent::getFormattedMessage)
                    .noneMatch(msg -> msg.contains(rawSecret) || msg.contains(rawRefreshSecret));
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }
}
