package kr.inuappcenterportal.inuportal.domain.chat.repository;

import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatRoomMember;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatMemberStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatRoom;
import kr.inuappcenterportal.inuportal.domain.member.model.Member;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ChatRoomMemberRepository extends JpaRepository<ChatRoomMember, Long> {
    Optional<ChatRoomMember> findByChatRoomAndMember(ChatRoom chatRoom, Member member);
    boolean existsByChatRoomAndMember(ChatRoom chatRoom, Member member);
    boolean existsByChatRoomIdAndMemberIdAndStatus(Long chatRoomId, Long memberId, ChatMemberStatus status);
    int countByChatRoom(ChatRoom chatRoom);
    List<ChatRoomMember> findAllByMemberAndStatus(Member member, ChatMemberStatus status);
    List<ChatRoomMember> findAllByMember(Member member);

    @Modifying(flushAutomatically = true)
    @Query("DELETE FROM ChatRoomMember m WHERE m.member = :source AND m.chatRoom.id IN (" +
           "SELECT tm.chatRoom.id FROM ChatRoomMember tm WHERE tm.member = :target)")
    int deleteConflictingBySourceAndTarget(@Param("source") Member source, @Param("target") Member target);

    @Modifying(flushAutomatically = true)
    @Query("UPDATE ChatRoomMember m SET m.member = :target WHERE m.member = :source")
    int transferMember(@Param("source") Member source, @Param("target") Member target);
    List<ChatRoomMember> findAllByChatRoom(ChatRoom chatRoom);
    List<ChatRoomMember> findAllByChatRoomAndStatus(ChatRoom chatRoom, ChatMemberStatus status);
    List<ChatRoomMember> findAllByChatRoomAndMemberIdIn(ChatRoom chatRoom, Collection<Long> memberIds);
    Optional<ChatRoomMember> findFirstByChatRoomAndStatusOrderByIdAsc(ChatRoom chatRoom, ChatMemberStatus status);
    int countByChatRoomAndStatus(ChatRoom chatRoom, ChatMemberStatus status);

    @Query("""
            select m
            from ChatRoomMember m
            join fetch m.chatRoom
            where m.member.id = :memberId and m.status = :status
            """)
    List<ChatRoomMember> findAllByMemberIdAndStatusWithRoom(@Param("memberId") Long memberId,
                                                            @Param("status") ChatMemberStatus status);
    long countByChatRoomAndLastReadMessageIdLessThan(ChatRoom chatRoom, Long messageId);

    @Query("""
            select m.chatRoom.id, count(m)
            from ChatRoomMember m
            where m.chatRoom.id in :roomIds and m.status = :status
            group by m.chatRoom.id
            """)
    List<Object[]> countParticipantsByRoomIds(@Param("roomIds") Collection<Long> roomIds,
                                              @Param("status") ChatMemberStatus status);

    @Query("""
            select m.lastReadMessageId
            from ChatRoomMember m
            where m.chatRoom = :chatRoom and m.status = :status
            order by m.lastReadMessageId asc
            """)
    List<Long> findSortedLastReadMessageIdsByChatRoomAndStatus(@Param("chatRoom") ChatRoom chatRoom,
                                                               @Param("status") ChatMemberStatus status);

    @Query("""
            select m.member.id
            from ChatRoomMember m
            where m.chatRoom.id = :roomId
            """)
    java.util.Set<Long> findMemberIdsByChatRoomId(@Param("roomId") Long roomId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE ChatRoomMember m SET m.lastReadMessageId = :messageId " +
           "WHERE m.chatRoom = :chatRoom AND m.member.id IN :memberIds AND m.status = 'JOINED'")
    void updateLastReadMessageIdByRoomAndMemberIds(@Param("chatRoom") ChatRoom chatRoom, 
                                                   @Param("memberIds") Collection<Long> memberIds, 
                                                   @Param("messageId") Long messageId);
}
