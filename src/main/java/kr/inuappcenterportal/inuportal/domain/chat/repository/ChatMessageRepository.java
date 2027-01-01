package kr.inuappcenterportal.inuportal.domain.chat.repository;

import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatMessage;
import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatRoom;
import kr.inuappcenterportal.inuportal.domain.member.model.Member;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.Optional;

public interface ChatMessageRepository extends JpaRepository<ChatMessage, Long> {
    List<ChatMessage> findTop50ByChatRoomOrderByCreateDateDesc(ChatRoom chatRoom);
    List<ChatMessage> findTop50ByChatRoomAndIdLessThanOrderByIdDesc(ChatRoom chatRoom, Long lastId);
    List<ChatMessage> findTop2ByChatRoomOrderByCreateDateDesc(ChatRoom chatRoom); // 최신 메시지 2개 조회
    Optional<ChatMessage> findTopByChatRoomOrderByCreateDateDesc(ChatRoom chatRoom);
    long countByChatRoomAndIdGreaterThan(ChatRoom chatRoom, Long lastReadMessageId);
    long countByChatRoomAndIdGreaterThanAndSenderNicknameNot(ChatRoom chatRoom, Long lastReadMessageId, String senderNickname);

    @Query("""
            SELECT crm.member.id, COUNT(cm.id)
            FROM ChatRoomMember crm
            JOIN ChatMessage cm ON cm.chatRoom = crm.chatRoom
            WHERE crm.member.id IN :memberIds
              AND crm.status = kr.inuappcenterportal.inuportal.domain.chat.enums.ChatMemberStatus.JOINED
              AND crm.chatRoom.status = kr.inuappcenterportal.inuportal.domain.chat.enums.ChatRoomStatus.ACTIVE
              AND cm.id > COALESCE(crm.lastReadMessageId, 0L)
              AND (cm.senderNickname IS NULL OR cm.senderNickname <> '알림')
            GROUP BY crm.member.id
            """)
    List<Object[]> countTotalUnreadByMemberIds(@Param("memberIds") List<Long> memberIds);

    @Modifying(flushAutomatically = true)
    @Query("UPDATE ChatMessage m SET m.sender = :target WHERE m.sender = :source")
    int transferSender(@Param("source") Member source, @Param("target") Member target);
}
