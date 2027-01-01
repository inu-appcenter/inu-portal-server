package kr.inuappcenterportal.inuportal.domain.chat.repository;

import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatRoomAutoJoinRule;
import kr.inuappcenterportal.inuportal.domain.chat.enums.AutoJoinTargetType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ChatRoomAutoJoinRuleRepository extends JpaRepository<ChatRoomAutoJoinRule, Long> {
    Optional<ChatRoomAutoJoinRule> findByChatRoomId(Long chatRoomId);

    @Query("""
            select r from ChatRoomAutoJoinRule r
            join fetch r.chatRoom c
            where r.autoJoinEnabled = true
              and c.status = kr.inuappcenterportal.inuportal.domain.chat.enums.ChatRoomStatus.ACTIVE
            """)
    List<ChatRoomAutoJoinRule> findAllActiveRulesWithChatRoom();

    @Query("""
            select r from ChatRoomAutoJoinRule r
            join fetch r.chatRoom c
            where r.discoverable = false
              and c.status = kr.inuappcenterportal.inuportal.domain.chat.enums.ChatRoomStatus.ACTIVE
              and c.joinClosed = false
            """)
    List<ChatRoomAutoJoinRule> findAllHiddenActiveRulesWithChatRoom();

    @Query("""
            select r from ChatRoomAutoJoinRule r
            join fetch r.chatRoom c
            order by r.id desc
            """)
    List<ChatRoomAutoJoinRule> findAllWithChatRoomOrderByIdDesc();

    @Query("""
            select case when count(r) > 0 then true else false end
            from ChatRoomAutoJoinRule r
            join r.chatRoom c
            where c.status = kr.inuappcenterportal.inuportal.domain.chat.enums.ChatRoomStatus.ACTIVE
              and r.targetType = :targetType
              and ((:targetValue is null and r.targetValue is null) or r.targetValue = :targetValue)
              and ((:targetAdmissionYear is null and r.targetAdmissionYear is null) or r.targetAdmissionYear = :targetAdmissionYear)
            """)
    boolean existsActiveRuleByTarget(@Param("targetType") AutoJoinTargetType targetType,
                                     @Param("targetValue") String targetValue,
                                     @Param("targetAdmissionYear") String targetAdmissionYear);
}
