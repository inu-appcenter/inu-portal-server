package kr.inuappcenterportal.inuportal.domain.chat.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatNotificationMode;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
@AllArgsConstructor
public class ChatNotificationModeRequestDto {

    @Schema(description = "채팅 알림 모드 (NORMAL: 일반 알림, SILENT: 무음 알림, OFF: 알림 받지 않기)", example = "SILENT")
    @NotNull(message = "알림 모드는 필수입니다.")
    private ChatNotificationMode mode;
}
