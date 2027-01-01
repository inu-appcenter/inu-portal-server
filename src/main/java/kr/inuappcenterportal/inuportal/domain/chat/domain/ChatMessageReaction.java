package kr.inuappcenterportal.inuportal.domain.chat.domain;

import jakarta.persistence.*;
import kr.inuappcenterportal.inuportal.global.model.BaseTimeEntity;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(
        name = "chat_message_reaction",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_chat_msg_reaction_msg_member_emoji",
                columnNames = {"chat_message_id", "member_id", "emoji"}
        ),
        indexes = @Index(
                name = "idx_chat_msg_reaction_msg",
                columnList = "chat_message_id"
        )
)
public class ChatMessageReaction extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "chat_message_id", nullable = false)
    private Long chatMessageId;

    @Column(name = "member_id", nullable = false)
    private Long memberId;

    @Column(name = "emoji", nullable = false, length = 16)
    private String emoji;

    @Builder
    public ChatMessageReaction(Long chatMessageId, Long memberId, String emoji) {
        this.chatMessageId = chatMessageId;
        this.memberId = memberId;
        this.emoji = emoji;
    }
}
