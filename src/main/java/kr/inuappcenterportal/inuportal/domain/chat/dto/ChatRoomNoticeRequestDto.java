package kr.inuappcenterportal.inuportal.domain.chat.dto;

import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
public class ChatRoomNoticeRequestDto {
    @NotNull(message = "공지로 등록할 메시지 ID는 필수입니다.")
    private Long messageId;
}
