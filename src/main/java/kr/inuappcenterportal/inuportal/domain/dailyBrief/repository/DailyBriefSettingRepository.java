package kr.inuappcenterportal.inuportal.domain.dailyBrief.repository;

import kr.inuappcenterportal.inuportal.domain.dailyBrief.model.DailyBriefSetting;
import kr.inuappcenterportal.inuportal.domain.member.model.Member;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface DailyBriefSettingRepository extends JpaRepository<DailyBriefSetting, Long> {

    Optional<DailyBriefSetting> findByMember(Member member);

    Optional<DailyBriefSetting> findByMemberId(Long memberId);

    void deleteByMember(Member member);

    @Query("SELECT s FROM DailyBriefSetting s JOIN FETCH s.member WHERE s.timetablePreAlertEnabled = true")
    List<DailyBriefSetting> findAllTimetablePreAlertEnabled();

    @Query("SELECT s FROM DailyBriefSetting s JOIN FETCH s.member WHERE s.timetableDailyBriefEnabled = true AND s.timetableDailyBriefTime = :time")
    List<DailyBriefSetting> findAllTimetableDailyBriefByTime(@Param("time") String time);

    @Query("SELECT s FROM DailyBriefSetting s JOIN FETCH s.member WHERE s.scheduleAlertEnabled = true AND s.scheduleDailyBriefTime = :time")
    List<DailyBriefSetting> findAllScheduleDailyBriefByTime(@Param("time") String time);

    @Modifying
    @Query(value = """
            INSERT INTO daily_brief_setting (
                member_id,
                timetable_alert_enabled,
                timetable_pre_alert_enabled,
                timetable_pre_alert_method,
                timetable_pre_alert_minutes,
                timetable_pre_alert_ongoing_enabled,
                timetable_daily_brief_enabled,
                timetable_daily_brief_time,
                schedule_alert_enabled,
                schedule_daily_brief_time,
                schedule_scope
            )
            SELECT 
                m.id,
                TRUE,
                TRUE,
                'NOW_BAR',
                10,
                FALSE,
                TRUE,
                '08:00',
                TRUE,
                '08:30',
                'ALL'
            FROM member m
            LEFT JOIN daily_brief_setting dbs ON m.id = dbs.member_id
            WHERE dbs.member_id IS NULL
              AND m.deleted_at IS NULL
              AND m.intip_joined_at IS NOT NULL
            """, nativeQuery = true)
    int backfillDefaultSettingsForAllMembers();

    @Modifying
    @Query(value = """
            UPDATE daily_brief_setting
            SET timetable_pre_alert_method = 'NOW_BAR'
            WHERE timetable_pre_alert_method IS NULL
            """, nativeQuery = true)
    int updateNullPreAlertMethodToNowBar();

    // 회원탈퇴 시 해당 회원의 데이터를 한 번에 지운다.
    @Modifying(flushAutomatically = true)
    @Query("delete from DailyBriefSetting d where d.member.id = :memberId")
    int deleteAllByMemberIdForWithdrawal(@Param("memberId") Long memberId);
}
