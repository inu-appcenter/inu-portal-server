package kr.inuappcenterportal.inuportal.domain.chat.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChatMessageReactionDetailDto {
    private String emoji;
    private Long chatRoomMemberId;
    private String displayName;
    private Long fireId;
    @JsonProperty("isMe")
    private boolean isMe;
    private LocalDateTime reactedAt;
}
