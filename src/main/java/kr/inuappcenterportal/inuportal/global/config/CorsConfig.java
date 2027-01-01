package kr.inuappcenterportal.inuportal.global.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

@Configuration
public class CorsConfig {

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();

        configuration.setAllowCredentials(true);
        configuration.setAllowedOriginPatterns(List.of(
                "https://portal.inuappcenter.kr",
                "https://portal-dev.inuappcenter.kr",
                "https://ultimate-sugang-web.inuappcenter.kr",
                "https://ultimate-sugang-web.pages.dev",
                "https://*.ultimate-sugang-web.pages.dev",
                "https://inu-sugang-simulator-dev.pages.dev",
                "https://*.inu-sugang-simulator-dev.pages.dev",
                "https://intip.inuappcenter.kr",
                "https://intip-test.pages.dev",
                "https://*.intip-test.pages.dev",
                "http://localhost:5173",
                "http://127.0.0.1:5173"
        ));
        configuration.addAllowedHeader("*");
        configuration.addAllowedMethod("*");

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);

        return source;
    }
}
