package kr.inuappcenterportal.inuportal.domain.communitybot.client;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.Map;

/**
 * inu-agent-core의 커뮤니티 봇 수동 트리거 API를 호출한다.
 */
@Slf4j
@Component
public class AgentCommunityBotClient {

    private final String baseUrl;
    private final String secret;
    private final RestClient restClient;

    public AgentCommunityBotClient(
            @Value("${agent.server.base-url:}") String baseUrl,
            @Value("${agent.server.internal-secret:}") String secret
    ) {
        this.baseUrl = baseUrl == null ? "" : baseUrl.replaceAll("/+$", "");
        this.secret = secret == null ? "" : secret.trim();
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5_000);
        factory.setReadTimeout(45_000);
        this.restClient = RestClient.builder().requestFactory(factory).build();
    }

    public boolean isConfigured() {
        return !baseUrl.isBlank() && !secret.isBlank();
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> triggerPost(boolean dryRun) {
        return post("/internal/community-bot/trigger-post", dryRun);
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> triggerReply(boolean dryRun) {
        return post("/internal/community-bot/trigger-reply", dryRun);
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> triggerAiCurate(boolean dryRun) {
        return post("/internal/community-bot/trigger-ai-curate", dryRun);
    }

    @SuppressWarnings("unchecked")
    public java.util.List<Map<String, Object>> getAiLogs(int limit) {
        if (!isConfigured()) {
            return java.util.List.of();
        }
        int clamped = Math.max(1, Math.min(100, limit));
        try {
            Map<String, Object> body = restClient.get()
                    .uri(baseUrl + "/internal/community-bot/ai-logs?limit=" + clamped)
                    .header("X-Internal-Secret", secret)
                    .retrieve()
                    .body(Map.class);
            if (body != null && body.get("data") instanceof java.util.List<?> list) {
                return (java.util.List<Map<String, Object>>) list;
            }
            return java.util.List.of();
        } catch (Exception e) {
            log.warn("agent_ai_logs_fetch_failed error={}", e.getMessage());
            return java.util.List.of();
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> post(String path, boolean dryRun) {
        if (!isConfigured()) {
            throw new IllegalStateException("agent.server.base-url, agent.server.internal-secret 설정이 필요합니다.");
        }
        return restClient.post()
                .uri(baseUrl + path)
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Internal-Secret", secret)
                .body(Map.of("dryRun", dryRun, "force", true))
                .retrieve()
                .body(Map.class);
    }
}
