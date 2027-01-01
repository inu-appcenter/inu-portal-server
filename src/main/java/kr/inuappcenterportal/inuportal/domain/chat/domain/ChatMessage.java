package kr.inuappcenterportal.inuportal.domain.chat.domain;

import jakarta.persistence.*;
import kr.inuappcenterportal.inuportal.domain.chat.enums.MessageType;
import kr.inuappcenterportal.inuportal.domain.member.model.Member;
import kr.inuappcenterportal.inuportal.global.model.BaseTimeEntity;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.springframework.data.domain.Persistable;

import java.time.LocalDateTime;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "chat_message", indexes = {
        @Index(name = "idx_chat_message_room_id", columnList = "chat_room_id, id"),
        @Index(name = "idx_chat_message_room_create_date", columnList = "chat_room_id, create_date")
})
public class ChatMessage extends BaseTimeEntity implements Persistable<Long> {

    @Id
    private Long id;

    @Transient
    private boolean isNew = true;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "chat_room_id", nullable = false)
    private ChatRoom chatRoom;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "member_id", nullable = false)
    private Member sender;

    @Column(nullable = false, length = 4000)
    private String content;

    @Column(name = "senderNickname", nullable = false)
    private String senderNickname; // 실명 또는 익명 닉네임 저장용

    @Column(name = "imageCount", nullable = false)
    private int imageCount;

    @Enumerated(EnumType.STRING)
    @Column(name = "messageType")
    private MessageType messageType;

    @Column(name = "extraData", length = 2000)
    private String extraData;

    @Column(name = "reply_to_message_id")
    private Long replyToMessageId;

    @Column(name = "reply_to_sender_nickname", length = 50)
    private String replyToSenderNickname;

    @Column(name = "reply_to_content", length = 200)
    private String replyToContent;

    @Builder
    public ChatMessage(Long id, ChatRoom chatRoom, Member sender, String content, String senderNickname, int imageCount, MessageType messageType, String extraData, Long replyToMessageId, String replyToSenderNickname, String replyToContent, LocalDateTime createDate, LocalDateTime modifiedDate) {
        this.id = id;
        this.chatRoom = chatRoom;
        this.sender = sender;
        this.content = content;
        this.senderNickname = senderNickname;
        this.imageCount = imageCount;
        this.messageType = messageType != null ? messageType : MessageType.TEXT;
        this.extraData = extraData;
        this.replyToMessageId = replyToMessageId;
        this.replyToSenderNickname = replyToSenderNickname;
        this.replyToContent = replyToContent;
        this.createDate = createDate;
        this.modifiedDate = modifiedDate;
    }

    @Override
    public boolean isNew() {
        return this.isNew;
    }

    @PostLoad
    @PostPersist
    void markNotNew() {
        this.isNew = false;
    }
}
