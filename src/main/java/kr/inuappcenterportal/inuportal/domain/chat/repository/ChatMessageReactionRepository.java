package kr.inuappcenterportal.inuportal.domain.chat.repository;

import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatMessageReaction;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ChatMessageReactionRepository extends JpaRepository<ChatMessageReaction, Long> {
    Optional<ChatMessageReaction> findByChatMessageIdAndMemberIdAndEmoji(Long chatMessageId, Long memberId, String emoji);
    List<ChatMessageReaction> findAllByChatMessageIdIn(Collection<Long> chatMessageIds);
    List<ChatMessageReaction> findAllByChatMessageId(Long chatMessageId);
    List<ChatMessageReaction> findAllByMemberId(Long memberId);

    @Modifying(flushAutomatically = true)
    @Query("DELETE FROM ChatMessageReaction r WHERE r.memberId = :sourceId AND EXISTS (" +
           "SELECT 1 FROM ChatMessageReaction tr WHERE tr.chatMessageId = r.chatMessageId AND tr.emoji = r.emoji AND tr.memberId = :targetId)")
    int deleteConflictingBySourceAndTarget(@Param("sourceId") Long sourceId, @Param("targetId") Long targetId);

    @Modifying(flushAutomatically = true)
    @Query("UPDATE ChatMessageReaction r SET r.memberId = :targetId WHERE r.memberId = :sourceId")
    int transferMemberId(@Param("sourceId") Long sourceId, @Param("targetId") Long targetId);
}
