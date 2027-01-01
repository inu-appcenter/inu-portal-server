package kr.inuappcenterportal.inuportal.domain.chat.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
public class AdminChatRoomMessageRequestDto {

    @NotBlank(message = "메시지 내용을 입력해주세요.")
    @Size(max = 1000, message = "메시지는 최대 1000자까지 입력할 수 있습니다.")
    private String content;

    private boolean pinAsNotice;
}
