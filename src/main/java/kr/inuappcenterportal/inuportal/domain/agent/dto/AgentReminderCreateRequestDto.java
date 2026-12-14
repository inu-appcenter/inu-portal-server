package kr.inuappcenterportal.inuportal.domain.agent.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import kr.inuappcenterportal.inuportal.domain.agent.enums.AgentReminderRepeatType;

@JsonIgnoreProperties(ignoreUnknown = true)
public record AgentReminderCreateRequestDto(
        String title,
        String targetTime,
        AgentReminderRepeatType repeatType,
        String targetTool,
        String toolParamsJson,
        String schedulesJson,
        String titleTemplate,
        String bodyTemplate,
        String route,
        String targetDate
) {
    public AgentReminderCreateRequestDto(
            String title,
            String targetTime,
            AgentReminderRepeatType repeatType,
            String targetTool,
            String toolParamsJson,
            String schedulesJson,
            String titleTemplate,
            String bodyTemplate,
            String route
    ) {
        this(title, targetTime, repeatType, targetTool, toolParamsJson, schedulesJson, titleTemplate, bodyTemplate, route, null);
    }
}
