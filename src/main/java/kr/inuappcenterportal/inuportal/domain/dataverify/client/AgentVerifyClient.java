package kr.inuappcenterportal.inuportal.domain.dataverify.client;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.Map;

/**
 * inu-agent-core의 범용 검증 잡 API(POST /internal/agent/verify/jobs)를 호출한다.
 */
@Slf4j
@Component
public class AgentVerifyClient {

    private final String baseUrl;
    private final String secret;
    private final String callbackBaseUrl;
    private final RestClient restClient;

    public AgentVerifyClient(
            @Value("${agent.server.base-url:}") String baseUrl,
            @Value("${agent.server.internal-secret:}") String secret,
            @Value("${agent.verify.callback-base-url:}") String callbackBaseUrl
    ) {
        this.baseUrl = baseUrl == null ? "" : baseUrl.replaceAll("/+$", "");
        this.secret = secret == null ? "" : secret;
        this.callbackBaseUrl = callbackBaseUrl == null ? "" : callbackBaseUrl.replaceAll("/+$", "");
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5_000);
        factory.setReadTimeout(10_000);
        this.restClient = RestClient.builder().requestFactory(factory).build();
    }

    public boolean isConfigured() {
        return !baseUrl.isBlank() && !secret.isBlank() && !callbackBaseUrl.isBlank();
    }

    public String buildCallbackUrl() {
        return callbackBaseUrl + "/internal/data-proposals/callback";
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> submitVerifyJob(Map<String, Object> payload) {
        if (!isConfigured()) {
            throw new IllegalStateException(
                    "agent.server.base-url, agent.server.internal-secret, agent.verify.callback-base-url 설정이 필요합니다."
            );
        }
        return restClient.post()
                .uri(baseUrl + "/internal/agent/verify/jobs")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Internal-Secret", secret)
                .body(payload)
                .retrieve()
                .body(Map.class);
    }
}
