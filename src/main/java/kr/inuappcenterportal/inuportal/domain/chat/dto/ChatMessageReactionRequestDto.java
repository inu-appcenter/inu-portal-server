package kr.inuappcenterportal.inuportal.domain.chat.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
public class ChatMessageReactionRequestDto {
    @NotBlank(message = "이모지는 필수입니다.")
    private String emoji;
}
