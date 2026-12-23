package kr.inuappcenterportal.inuportal.domain.firebase.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * inu-agent-core가 선톡 푸시 발송을 요청할 때 보내는 내부 DTO.
 * 구버전 앱 호환을 위해 path가 비어 있으면 messageId 기반 /ai?messageId=... 경로로 정규화한다.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record InternalAgentPushRequestDto(
        @NotNull Long memberId,
        @NotBlank @Size(max = 120) String title,
        @NotBlank @Size(max = 500) String body,
        Long messageId,
        @Size(max = 255) String path
) {
    public String resolvePath() {
        if (path != null && !path.isBlank() && path.trim().startsWith("/")) {
            return path.trim();
        }
        if (messageId != null && messageId > 0) {
            return "/ai?messageId=" + messageId;
        }
        return "/ai";
    }
}
