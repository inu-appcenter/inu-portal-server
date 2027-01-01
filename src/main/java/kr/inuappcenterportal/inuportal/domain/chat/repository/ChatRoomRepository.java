package kr.inuappcenterportal.inuportal.domain.chat.repository;

import jakarta.persistence.LockModeType;
import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatRoom;
import kr.inuappcenterportal.inuportal.domain.member.model.Member;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface ChatRoomRepository extends JpaRepository<ChatRoom, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM ChatRoom r WHERE r.id = :id")
    Optional<ChatRoom> findByIdForUpdate(@Param("id") Long id);

    @Query("SELECT r FROM ChatRoom r " +
           "WHERE r.type = kr.inuappcenterportal.inuportal.domain.chat.enums.ChatRoomType.OPEN " +
           "AND r.status = kr.inuappcenterportal.inuportal.domain.chat.enums.ChatRoomStatus.ACTIVE " +
           "AND r.joinClosed = false " +
           "AND (:search IS NULL OR r.title LIKE %:search%) " +
           "AND NOT EXISTS (" +
           "  SELECT 1 FROM ChatRoomAutoJoinRule rule " +
           "  WHERE rule.chatRoom = r AND rule.discoverable = false" +
           ") " +
           "ORDER BY r.createDate DESC")
    Page<ChatRoom> findOpenChatRooms(@Param("search") String search, Pageable pageable);

    @Modifying(flushAutomatically = true)
    @Query("UPDATE ChatRoom r SET r.creator = :target WHERE r.creator = :source")
    int transferCreator(@Param("source") Member source, @Param("target") Member target);
}
