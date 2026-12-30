package kr.inuappcenterportal.inuportal.domain.stats.repository;

import kr.inuappcenterportal.inuportal.global.logging.domain.SummaryMemberLog;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 하루 단위 로그 요약(summary_*)과 회원 테이블에서 기간 통계를 읽는다.
 *
 * 같은 날짜의 요약이 여러 번 저장된 경우(날짜에 유일 제약이 없음) id가 가장 작은 요약 하나만 읽는다.
 */
public interface AdminStatsRepository extends Repository<SummaryMemberLog, Long> {

    /**
     * 요약 로그의 날짜별 접속 ID. 회원/비회원 분류는 Java에서 한다.
     * (member_id 문자열과 CAST(회원 id)를 SQL에서 비교하면 MySQL에서 콜레이션 충돌이 난다)
     */
    @Query("""
    SELECT new kr.inuappcenterportal.inuportal.domain.stats.repository.StatsRows$DailyVisitor(s.date, i.memberId)
    FROM SummaryMemberLog s, SummaryMemberLogItem i
    WHERE i.summaryMemberLogId = s.id
      AND s.id = (SELECT MIN(s2.id) FROM SummaryMemberLog s2 WHERE s2.date = s.date)
      AND s.date BETWEEN :from AND :to
""")
    List<StatsRows.DailyVisitor> findDailyVisitors(@Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query("""
    SELECT DISTINCT s.date
    FROM SummaryMemberLog s
    WHERE s.date BETWEEN :from AND :to
""")
    List<LocalDate> findSummarizedDates(@Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query("SELECT m.id FROM Member m WHERE m.deletedAt IS NULL AND m.intipJoinedAt IS NOT NULL")
    List<Long> findAllMemberIds();

    @Query("""
    SELECT new kr.inuappcenterportal.inuportal.domain.stats.repository.StatsRows$MemberJoin(m.id, m.intipJoinedAt)
    FROM Member m
    WHERE m.intipJoinedAt IS NOT NULL
      AND m.intipJoinedAt >= :start AND m.intipJoinedAt < :end
""")
    List<StatsRows.MemberJoin> findMemberJoins(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    @Query("""
    SELECT new kr.inuappcenterportal.inuportal.domain.stats.repository.StatsRows$ApiDaily(s.date, i.method, i.uri, i.apiCount)
    FROM SummaryApiLog s, SummaryApiLogItem i
    WHERE i.summaryApiLogId = s.id
      AND s.id = (SELECT MIN(s2.id) FROM SummaryApiLog s2 WHERE s2.date = s.date)
      AND s.date BETWEEN :from AND :to
""")
    List<StatsRows.ApiDaily> findApiDaily(@Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query("""
    SELECT new kr.inuappcenterportal.inuportal.domain.stats.repository.StatsRows$ApiFirstSeen(i.method, i.uri, MIN(s.date))
    FROM SummaryApiLog s, SummaryApiLogItem i
    WHERE i.summaryApiLogId = s.id
    GROUP BY i.method, i.uri
""")
    List<StatsRows.ApiFirstSeen> findApiFirstSeen();
}
