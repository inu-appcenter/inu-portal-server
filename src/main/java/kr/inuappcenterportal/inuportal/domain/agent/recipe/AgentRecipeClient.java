package kr.inuappcenterportal.inuportal.domain.agent.recipe;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 에이전트 서버의 예약 작업 내부 API(POST /internal/agent/jobs/run)를 부른다.
 * 서버 간 비밀값은 X-Internal-Secret 헤더로 보낸다.
 */
@Slf4j
@Component
public class AgentRecipeClient {

    static final int READ_TIMEOUT_MS = 75_000; // 에이전트 서버 실행 제한(60초)보다 조금 길게

    private final String baseUrl;
    private final String secret;
    private final RestClient restClient;

    public AgentRecipeClient(
            @Value("${agent.server.base-url:}") String baseUrl,
            @Value("${agent.server.internal-secret:}") String secret
    ) {
        this.baseUrl = baseUrl == null ? "" : baseUrl.replaceAll("/+$", "");
        this.secret = secret == null ? "" : secret;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5_000);
        factory.setReadTimeout(READ_TIMEOUT_MS);
        this.restClient = RestClient.builder().requestFactory(factory).build();
    }

    public boolean isConfigured() {
        return !baseUrl.isBlank() && !secret.isBlank();
    }

    public AgentRecipeRunResult run(Long reminderId, Long memberId, String recipeJson, boolean manual) {
        if (!isConfigured()) {
            throw new IllegalStateException("agent.server.base-url / agent.server.internal-secret 설정이 없습니다.");
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("reminderId", reminderId);
        body.put("memberId", memberId);
        body.put("recipe", recipeJson);
        body.put("manual", manual);
        body.put("runAt", java.time.OffsetDateTime.now().toString());
        AgentRecipeRunResult result = restClient.post()
                .uri(baseUrl + "/internal/agent/jobs/run")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Internal-Secret", secret)
                .body(body)
                .retrieve()
                .body(AgentRecipeRunResult.class);
        return result != null ? result : new AgentRecipeRunResult(false, null, null, null, "error", null, "빈 응답");
    }
}
