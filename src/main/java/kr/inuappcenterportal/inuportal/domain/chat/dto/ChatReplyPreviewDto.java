package kr.inuappcenterportal.inuportal.domain.chat.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChatReplyPreviewDto {
    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private Long messageId;
    private String senderNickname;
    private String content;
}
