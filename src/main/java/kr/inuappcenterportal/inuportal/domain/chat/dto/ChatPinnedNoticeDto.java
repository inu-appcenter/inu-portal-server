package kr.inuappcenterportal.inuportal.domain.chat.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatRoom;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChatPinnedNoticeDto {
    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private Long messageId;
    private String content;
    private String senderNickname;
    private LocalDateTime pinnedAt;

    public static ChatPinnedNoticeDto from(ChatRoom room) {
        if (room == null || room.getPinnedMessageId() == null) {
            return null;
        }
        return ChatPinnedNoticeDto.builder()
                .messageId(room.getPinnedMessageId())
                .content(room.getPinnedMessageContent())
                .senderNickname(room.getPinnedMessageSender())
                .pinnedAt(room.getPinnedAt())
                .build();
    }
}
