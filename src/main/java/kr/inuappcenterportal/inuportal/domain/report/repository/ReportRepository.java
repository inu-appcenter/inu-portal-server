package kr.inuappcenterportal.inuportal.domain.report.repository;

import kr.inuappcenterportal.inuportal.domain.report.model.Report;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface ReportRepository extends JpaRepository<Report,Long> {

    Page<Report> findAllBy(Pageable pageable);
    boolean existsByPostIdAndMemberId(Long postId, Long memberId);
    @Query("SELECT CASE WHEN COUNT(r) > 0 THEN true ELSE false END FROM Report r " +
            "WHERE r.postId = :postId AND r.memberId = :memberId " +
            "AND (r.comment IS NULL OR r.comment NOT LIKE '[댓글 신고%')")
    boolean existsByPostIdAndMemberIdExcludingReplyReports(@Param("postId") Long postId, @Param("memberId") Long memberId);
    @Query("SELECT r.postId FROM Report r WHERE r.memberId = :memberId AND r.postId IS NOT NULL " +
            "AND (r.comment IS NULL OR r.comment NOT LIKE '[댓글 신고%')")
    List<Long> findPostIdsByMemberId(@Param("memberId") Long memberId);
}
