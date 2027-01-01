package kr.inuappcenterportal.inuportal.domain.chat.domain;

import jakarta.persistence.*;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatMemberStatus;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatNotificationMode;
import kr.inuappcenterportal.inuportal.domain.member.model.Member;
import kr.inuappcenterportal.inuportal.global.model.BaseTimeEntity;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(
        name = "chat_room_member",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_chat_room_member_room_member",
                columnNames = {"chat_room_id", "member_id"}
        ),
        indexes = {
                @Index(name = "idx_chat_room_member_member_status", columnList = "member_id, status"),
                @Index(name = "idx_chat_room_member_room_status_read", columnList = "chat_room_id, status, last_read_message_id")
        }
)
public class ChatRoomMember extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "chat_room_id", nullable = false)
    private ChatRoom chatRoom;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "member_id", nullable = false)
    private Member member;

    @Column(name = "last_read_message_id")
    private Long lastReadMessageId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ChatMemberStatus status;

    @Column(name = "push_enabled")
    private Boolean pushEnabled = true;

    @Enumerated(EnumType.STRING)
    @Column(name = "notification_mode", length = 16)
    private ChatNotificationMode notificationMode;

    @Column(name = "custom_title")
    private String customTitle;

    @Column(name = "anonymous_nickname", length = 30)
    private String anonymousNickname;

    @Builder
    public ChatRoomMember(ChatRoom chatRoom, Member member, String customTitle) {
        this.chatRoom = chatRoom;
        this.member = member;
        this.status = ChatMemberStatus.JOINED;
        this.lastReadMessageId = 0L;
        this.customTitle = customTitle;
    }

    public void updateCustomTitle(String customTitle) {
        this.customTitle = customTitle;
    }

    public void assignAnonymousNickname(String anonymousNickname) {
        this.anonymousNickname = anonymousNickname;
    }

    public void leave() {
        this.status = ChatMemberStatus.LEFT;
    }

    public void updateLastReadMessageId(Long messageId) {
        if (this.lastReadMessageId == null || messageId > this.lastReadMessageId) {
            this.lastReadMessageId = messageId;
        }
    }

    public void rejoin() {
        this.status = ChatMemberStatus.JOINED;
    }

    public void kick() {
        this.status = ChatMemberStatus.KICKED;
    }

    public ChatNotificationMode getResolvedNotificationMode() {
        if (this.notificationMode != null) {
            return this.notificationMode;
        }
        return Boolean.FALSE.equals(this.pushEnabled) ? ChatNotificationMode.SILENT : ChatNotificationMode.NORMAL;
    }

    public void updateNotificationMode(ChatNotificationMode mode) {
        ChatNotificationMode resolved = mode != null ? mode : ChatNotificationMode.NORMAL;
        this.notificationMode = resolved;
        this.pushEnabled = (resolved == ChatNotificationMode.NORMAL);
    }

    public void togglePush() {
        if (this.pushEnabled == null) {
            this.pushEnabled = false; // 기본값이 true이므로 토글하면 false가 됨
        } else {
            this.pushEnabled = !this.pushEnabled;
        }
        this.notificationMode = Boolean.TRUE.equals(this.pushEnabled)
                ? ChatNotificationMode.NORMAL
                : ChatNotificationMode.SILENT;
    }
}
