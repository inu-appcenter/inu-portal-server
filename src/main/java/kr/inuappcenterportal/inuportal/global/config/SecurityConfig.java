package kr.inuappcenterportal.inuportal.global.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import kr.inuappcenterportal.inuportal.global.exception.CustomAccessDeniedHandler;
import kr.inuappcenterportal.inuportal.global.exception.CustomAuthenticationEntryPoint;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.actuate.autoconfigure.security.servlet.EndpointRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

@EnableWebSecurity
@Configuration
public class SecurityConfig {

    private final TokenProvider tokenProvider;
    private final ObjectMapper objectMapper;
    private final String internalSecret;

    @Autowired
    public SecurityConfig(
            TokenProvider tokenProvider,
            ObjectMapper objectMapper,
            @Value("${agent.server.internal-secret:}") String internalSecret
    ) {
        this.tokenProvider = tokenProvider;
        this.objectMapper = objectMapper;
        this.internalSecret = internalSecret == null ? "" : internalSecret.trim();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity httpSecurity) throws Exception {

        httpSecurity
                .cors(Customizer.withDefaults())
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS));

        httpSecurity
                .authorizeHttpRequests(auth -> auth
                        // CORS Preflight (OPTIONS) 요청 최우선 허용
                        .requestMatchers(CorsUtils::isPreFlightRequest).permitAll()
                        // SSE 및 비동기/에러 디스패처 허용
                        .dispatcherTypeMatchers(jakarta.servlet.DispatcherType.ASYNC, jakarta.servlet.DispatcherType.ERROR).permitAll()
                        // 최우선 허용 설정
                        .requestMatchers("/api/campus-map/admin/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/chat-rooms/open", "/api/chat-rooms/*/messages/public").permitAll()
                        // 친구추가 링크는 비로그인 상태에서도 "누구의 링크인지" 미리보기가 가능해야 한다.
                        .requestMatchers(HttpMethod.GET, "/api/friends/invite/*").permitAll()
                        // 시간 맞추기 참여 링크도 비로그인 상태에서 미리보기가 가능해야 한다.
                        .requestMatchers(HttpMethod.GET, "/api/schedule-polls/join/*").permitAll()
                        // 관리 포트(8081)는 외부에 공개하지 않으므로 수집용 prometheus만 인증 없이 허용한다.
                        .requestMatchers(EndpointRequest.to("prometheus")).permitAll()
                        .requestMatchers("/swagger", "/swagger-ui.html", "/swagger-ui/**", "/api-docs", "/api-docs/**", "/v3/api-docs/**", "/images/**", "/ws-chat/**", "/api/search", "/api/search/unified", "/api/notices", "/api/notices/**", "/api/schedules", "/api/schedules/**", "/error").permitAll()

                        // 공통 GET 허용 설정
                        .requestMatchers(HttpMethod.GET, "/api/posts/**", "/api/posts", "/api/cafeterias", "/api/weathers", "/api/buses/**", "/api/buses", "/api/councilNotices", "/api/councilNotices/**", "/api/petitions", "/api/petitions/**", "/api/reservations/quantity/**", "/api/directory", "/api/directory/**", "/api/categories/**", "/api/images/**", "/api/books/**", "/api/items/**", "/api/lost/**", "/api/clubs", "/api/clubs/**", "/api/feature-flags", "/api/semesters", "/api/search/unified", "/api/departments", "/api/course-offerings", "/api/course-offerings/**", "/api/syllabus", "/api/syllabus/**", "/api/campus-map/places", "/api/campus-map/places/**").permitAll()


                        // 인증 없이 접근 가능한 GET/POST 설정 (내부 API는 컨트롤러에서 X-Internal-Secret으로 직접 검증)
                        .requestMatchers(HttpMethod.GET, "/internal/community/**").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/members/login", "/api/members/refresh", "/api/members/freshman-login", "/api/tokens", "/api/logs/**", "/api/agent/chat", "/api/agent/chat/stream", "/internal/push/agent", "/internal/data-proposals/callback", "/internal/community/**").permitAll()


                        // ADMIN 권한 전용 설정
                        .requestMatchers(HttpMethod.GET, "/api/reservations/item/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.POST, "/api/directory/sync", "/api/directory/sources/sync", "/api/directory/college-office-contacts/sync", "/api/semesters/sync", "/api/courses/sync", "/api/course-offerings/sync", "/api/course-offerings/legacy", "/api/syllabus", "/api/search/admin/**", "/api/campus-map/admin/**").hasRole("ADMIN")
                        .requestMatchers("/api/admin/data-proposals/**", "/api/admin/data-verify/**", "/api/admin/community-bots/**", "/api/admin/categories", "/api/admin/categories/**", "/api/admin/chat-rooms/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/logs/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.PATCH, "/api/suggestions/*/status").hasRole("ADMIN")
                        .requestMatchers("/api/members/all", "/api/reports", "/api/images", "/api/images/**", "/api/categories", "/api/councilNotices", "/api/councilNotices/**", "/api/books/**", "/api/items/**", "/api/lost/**", "/api/clubs/**", "/api/tokens/admin/**", "/api/admin/feature-flags/**", "/api/admin/stats", "/api/admin/stats/**", "/api/search/admin/**").hasRole("ADMIN")

                        // USER 또는 ADMIN 권한 설정
                        .requestMatchers(HttpMethod.POST, "/api/reports/**", "/api/portal/**").hasAnyRole("USER", "ADMIN")
                        .requestMatchers("/api/chat-rooms/**", "/api/members/**", "/api/members", "/api/friends", "/api/friends/**", "/api/tokens", "/api/posts/**", "/api/posts", "/api/fires/**", "/api/petitions", "/api/petitions/**", "/api/replies/**", "/api/reservations/**", "/api/folders/**", "/api/folders", "/api/search/**", "/api/keywords/**", "/api/suggestions", "/api/suggestions/**", "/api/campus-map/**", "/api/courses/*/reviews", "/api/courses/*/reviews/**", "/api/course-reviews/**", "/api/reviews/**", "/api/my/course-reviews").hasAnyRole("USER", "ADMIN")

                        // 추가 인증 필요 설정
                        .requestMatchers("/mcp", "/mcp/**", "/api/mcp", "/api/mcp/**").access((authentication, context) -> {
                            var currentAuth = authentication.get();
                            boolean hasUserRole = currentAuth != null
                                    && currentAuth.isAuthenticated()
                                    && !(currentAuth instanceof AnonymousAuthenticationToken)
                                    && currentAuth.getAuthorities().stream().anyMatch(a ->
                                    "ROLE_USER".equals(a.getAuthority()) || "ROLE_ADMIN".equals(a.getAuthority()));
                            if (hasUserRole) {
                                return new AuthorizationDecision(true);
                            }
                            String provided = context.getRequest().getHeader("X-Internal-Secret");
                            boolean hasValidSecret = !internalSecret.isEmpty()
                                    && provided != null
                                    && !provided.isBlank()
                                    && MessageDigest.isEqual(
                                    internalSecret.getBytes(StandardCharsets.UTF_8),
                                    provided.trim().getBytes(StandardCharsets.UTF_8)
                            );
                            return new AuthorizationDecision(hasValidSecret);
                        })
                        .requestMatchers(HttpMethod.POST, "/api/chat/messages").authenticated()

                        // 나머지 모든 요청
                        .anyRequest().authenticated()
                );

        httpSecurity
                .addFilterBefore(new JwtAuthenticationFilter(tokenProvider), UsernamePasswordAuthenticationFilter.class)
                .exceptionHandling(exception -> exception.accessDeniedHandler(new CustomAccessDeniedHandler(objectMapper))
                        .authenticationEntryPoint(new CustomAuthenticationEntryPoint(objectMapper)));

        return httpSecurity.build();
    }
}