package kr.inuappcenterportal.inuportal.domain.chat.repository;

import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatMessageReaction;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ChatMessageReactionRepository extends JpaRepository<ChatMessageReaction, Long> {
    Optional<ChatMessageReaction> findByChatMessageIdAndMemberIdAndEmoji(Long chatMessageId, Long memberId, String emoji);
    List<ChatMessageReaction> findAllByChatMessageIdIn(Collection<Long> chatMessageIds);
    List<ChatMessageReaction> findAllByChatMessageId(Long chatMessageId);
}
