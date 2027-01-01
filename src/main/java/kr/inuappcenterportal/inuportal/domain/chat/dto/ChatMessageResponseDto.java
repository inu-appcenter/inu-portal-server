package kr.inuappcenterportal.inuportal.domain.chat.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonInclude;
import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatMessage;
import kr.inuappcenterportal.inuportal.domain.chat.enums.MessageType;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.List;

@Getter
@NoArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ChatMessageResponseDto {
    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private Long messageId;
    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private Long roomId;
    private String senderNickname;
    private String senderHash; // 본인 여부 확인용 해시
    private String content;
    private int imageCount;
    private int unreadCount;
    private String senderAlias;
    private Long senderChatRoomMemberId;
    private MessageType messageType;
    private String extraData;
    private ChatReplyPreviewDto replyTo;
    private List<ChatReactionSummaryDto> reactions;
    private LocalDateTime createDate; // createdAt 대신 createDate 사용

    @Builder
    public ChatMessageResponseDto(Long messageId, Long roomId, String senderNickname, String senderHash, String content, int imageCount, int unreadCount, String senderAlias, Long senderChatRoomMemberId, MessageType messageType, String extraData, ChatReplyPreviewDto replyTo, List<ChatReactionSummaryDto> reactions, LocalDateTime createDate) {
        this.messageId = messageId;
        this.roomId = roomId;
        this.senderNickname = senderNickname;
        this.senderHash = senderHash;
        this.content = content;
        this.imageCount = imageCount;
        this.unreadCount = unreadCount;
        this.senderAlias = senderAlias;
        this.senderChatRoomMemberId = senderChatRoomMemberId;
        this.messageType = messageType != null ? messageType : MessageType.TEXT;
        this.extraData = extraData;
        this.replyTo = replyTo;
        this.reactions = reactions;
        this.createDate = createDate;
    }

    public static ChatReplyPreviewDto toReplyPreview(ChatMessage message) {
        if (message == null || message.getReplyToMessageId() == null) {
            return null;
        }
        return ChatReplyPreviewDto.builder()
                .messageId(message.getReplyToMessageId())
                .senderNickname(message.getReplyToSenderNickname())
                .content(message.getReplyToContent())
                .build();
    }

    public static ChatMessageResponseDto of(ChatMessage chatMessage, Long senderChatRoomMemberId) {
        return ChatMessageResponseDto.builder()
                .messageId(chatMessage.getId())
                .roomId(chatMessage.getChatRoom().getId())
                .senderNickname(chatMessage.getSenderNickname())
                .senderHash(null) // DB 조회 시에는 null (필요 시 채워넣기)
                .senderChatRoomMemberId(senderChatRoomMemberId)
                .content(chatMessage.getContent())
                .imageCount(chatMessage.getImageCount())
                .messageType(chatMessage.getMessageType())
                .extraData(chatMessage.getExtraData())
                .replyTo(toReplyPreview(chatMessage))
                .createDate(chatMessage.getCreateDate()) // getCreatedAt() 대신 getCreateDate() 사용
                .build();
    }
}
