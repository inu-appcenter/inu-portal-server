package kr.inuappcenterportal.inuportal.domain.reply.repository;

import io.lettuce.core.dynamic.annotation.Param;
import jakarta.persistence.LockModeType;
import kr.inuappcenterportal.inuportal.domain.member.model.Member;
import kr.inuappcenterportal.inuportal.domain.post.model.Post;
import kr.inuappcenterportal.inuportal.domain.reply.model.Reply;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface ReplyRepository extends JpaRepository<Reply,Long> {
    Optional<Reply> findByIdAndIsDeletedFalse(Long id);

    List<Reply> findAllByMemberAndIsDeletedFalse(Member member, Sort sort);
    Optional<Reply> findFirstByMemberAndPost(Member member, Post post);


    @Query("SELECT r FROM Reply r LEFT JOIN FETCH r.member m WHERE r.post = :post AND (r.isDeleted = false OR EXISTS ( SELECT 1 FROM Reply rr WHERE rr.reply = r AND rr.isDeleted = false )) ")
    List<Reply> findAllNonDeletedOrHavingChildren(@Param("post") Post post);

    @Query("SELECT r FROM Reply r LEFT JOIN FETCH r.member m WHERE r.post = :post AND r.isDeleted = false AND r.good>=5 ORDER BY r.good DESC, r.id DESC  LIMIT 3")
    List<Reply> findBestReplies(@Param("post") Post post);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM Reply r WHERE r.id =:id AND r.isDeleted = false")
    Optional<Reply> findByIdWithLock(Long id);

    @Query("SELECT DISTINCT r.member FROM Reply r WHERE r.reply = :parentReply AND r.isDeleted = false AND r.member IS NOT NULL")
    List<Member> findReReplyMembersByParentReply(@Param("parentReply") Reply parentReply);

    @Modifying
    @Query("UPDATE Reply r SET r.member = :targetMember WHERE r.member = :sourceMember")
    int transferMember(@org.springframework.data.repository.query.Param("sourceMember") Member sourceMember, @org.springframework.data.repository.query.Param("targetMember") Member targetMember);

    boolean existsByMember(Member member);

    @Query("SELECT COUNT(r) FROM Reply r WHERE r.member = :member AND r.isDeleted = false")
    long countActiveByMember(@org.springframework.data.repository.query.Param("member") Member member);

    @Query("SELECT COUNT(r) FROM Reply r WHERE r.member = :member AND r.isDeleted = false AND r.createDate >= :since")
    long countActiveByMemberSince(@org.springframework.data.repository.query.Param("member") Member member, @org.springframework.data.repository.query.Param("since") java.time.LocalDateTime since);

    @Query("SELECT COUNT(r) FROM Reply r JOIN r.member m WHERE r.post = :post AND r.isDeleted = false AND m.memberType = kr.inuappcenterportal.inuportal.domain.member.enums.MemberType.BOT")
    long countBotRepliesByPost(@org.springframework.data.repository.query.Param("post") Post post);

    @Query("SELECT r FROM Reply r JOIN FETCH r.post p WHERE r.member = :member AND r.isDeleted = false ORDER BY r.id DESC")
    List<Reply> findRecentByMember(@org.springframework.data.repository.query.Param("member") Member member, org.springframework.data.domain.Pageable pageable);
}
