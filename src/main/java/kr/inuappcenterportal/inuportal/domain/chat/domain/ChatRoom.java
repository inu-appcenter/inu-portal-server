package kr.inuappcenterportal.inuportal.domain.chat.domain;

import jakarta.persistence.*;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatIdentityMode;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatRoomStatus;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatRoomType;
import kr.inuappcenterportal.inuportal.domain.member.model.Member;
import kr.inuappcenterportal.inuportal.global.model.BaseTimeEntity;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "chat_room")
public class ChatRoom extends BaseTimeEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String title;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(nullable = false)
    private int maxCapacity;

    @Column(nullable = false)
    private boolean isAnonymous;

    @Enumerated(EnumType.STRING)
    @Column(name = "identity_mode", nullable = false, length = 20)
    private ChatIdentityMode identityMode = ChatIdentityMode.NICKNAME;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ChatRoomType type;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ChatRoomStatus status;

    @Column(nullable = false)
    private boolean isOfficial;

    @Column(name = "join_closed", nullable = false)
    private boolean joinClosed = false;

    private String thumbnailUrl;

    @Column(name = "pinned_message_id")
    private Long pinnedMessageId;

    @Column(name = "pinned_message_content", length = 500)
    private String pinnedMessageContent;

    @Column(name = "pinned_message_sender", length = 50)
    private String pinnedMessageSender;

    @Column(name = "pinned_at")
    private LocalDateTime pinnedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "creator_id", nullable = false)
    private Member creator;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "source_room_id")
    private ChatRoom sourceRoom;

    @Builder
    public ChatRoom(String title, String description, int maxCapacity, boolean isAnonymous, ChatIdentityMode identityMode, ChatRoomType type, Member creator, boolean isOfficial, String thumbnailUrl, ChatRoom sourceRoom) {
        this.title = title;
        this.description = description;
        this.maxCapacity = maxCapacity;
        this.type = type;
        this.identityMode = resolveIdentityMode(identityMode, isAnonymous, type);
        this.isAnonymous = this.identityMode.isAnonymous();
        this.status = ChatRoomStatus.ACTIVE;
        this.creator = creator;
        this.isOfficial = isOfficial;
        this.thumbnailUrl = thumbnailUrl;
        this.sourceRoom = sourceRoom;
    }

    private static ChatIdentityMode resolveIdentityMode(ChatIdentityMode identityMode, boolean isAnonymous, ChatRoomType type) {
        if (identityMode != null) {
            return identityMode;
        }
        if (isAnonymous) {
            return ChatIdentityMode.ANONYMOUS;
        }
        return type == ChatRoomType.PERSONAL ? ChatIdentityMode.REAL_NAME : ChatIdentityMode.NICKNAME;
    }

    public ChatIdentityMode getResolvedIdentityMode() {
        return resolveIdentityMode(this.identityMode, this.isAnonymous, this.type);
    }

    public void close() {
        this.status = ChatRoomStatus.CLOSED;
    }

    public void updateJoinClosed(boolean joinClosed) {
        this.joinClosed = joinClosed;
    }

    public void updateTitle(String title) {
        this.title = title;
    }

    public void updateInfo(String title, String description, String thumbnailUrl, int maxCapacity) {
        this.title = title;
        this.description = description;
        this.thumbnailUrl = thumbnailUrl;
        this.maxCapacity = maxCapacity;
    }

    public void updateCreator(Member newCreator) {
        this.creator = newCreator;
    }

    public void pinNotice(Long messageId, String content, String senderNickname, LocalDateTime pinnedAt) {
        this.pinnedMessageId = messageId;
        this.pinnedMessageContent = content;
        this.pinnedMessageSender = senderNickname;
        this.pinnedAt = pinnedAt;
    }

    public void clearNotice() {
        this.pinnedMessageId = null;
        this.pinnedMessageContent = null;
        this.pinnedMessageSender = null;
        this.pinnedAt = null;
    }
}
