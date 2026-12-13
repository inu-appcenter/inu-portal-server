package kr.inuappcenterportal.inuportal.domain.agent.recipe;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Map;

/** 에이전트 서버 예약 작업 실행 결과. status: ok | empty | error | failed | recompiled | skipped */
@JsonIgnoreProperties(ignoreUnknown = true)
public record AgentRecipeRunResult(
        @JsonProperty("notify") boolean shouldNotify,
        String title,
        String body,
        String route,
        String status,
        Map<String, Object> recipe,
        String detail
) {
    public boolean failed() {
        return "failed".equalsIgnoreCase(status);
    }
}
