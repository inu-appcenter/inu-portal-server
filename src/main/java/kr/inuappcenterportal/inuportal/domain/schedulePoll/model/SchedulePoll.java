package kr.inuappcenterportal.inuportal.domain.schedulePoll.model;

import jakarta.persistence.*;
import kr.inuappcenterportal.inuportal.domain.member.model.Member;
import kr.inuappcenterportal.inuportal.domain.schedulePoll.enums.DurationMode;
import kr.inuappcenterportal.inuportal.domain.schedulePoll.enums.PollDay;
import kr.inuappcenterportal.inuportal.domain.schedulePoll.enums.SchedulePollStatus;
import kr.inuappcenterportal.inuportal.global.model.BaseTimeEntity;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(
        name = "schedule_poll",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_schedule_poll_link_token", columnNames = {"link_token"})
        },
        indexes = {
                // 마감 스케줄러 조회(status <> CLOSED AND deadline_at <= now)용
                @Index(name = "idx_schedule_poll_due", columnList = "status, deadline_at")
        }
)
public class SchedulePoll extends BaseTimeEntity {

    public static final int MAX_PARTICIPANTS = 10;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "creator_id", nullable = false)
    private Member creator;

    @Column(nullable = false, length = 30)
    private String title;

    @Column(name = "is_recurring", nullable = false)
    private boolean recurring;

    // "MON,WED,FRI"(월→일 순). 정기면 항상 값이 있다.
    // 일회성이면 기간 중 이 요일만 열로 쓴다. NULL이면 모든 요일
    @Column(length = 27)
    private String days;

    // 일회성일 때만 값이 있다.
    @Column(name = "start_date")
    private LocalDate startDate;

    @Column(name = "end_date")
    private LocalDate endDate;

    // 일회성일 때 기간 안에서 뺄 날짜. "2026-11-11,2026-11-12"(날짜순). NULL이면 빼지 않음
    @Column(name = "excluded_dates", length = 160)
    private String excludedDates;

    // 하루 시작부터의 분. "24:00"을 담으려고 시각 타입 대신 숫자로 저장한다. (09:00 → 540, 24:00 → 1440)
    @Column(name = "range_start_min", nullable = false)
    private int rangeStartMinutes;

    @Column(name = "range_end_min", nullable = false)
    private int rangeEndMinutes;

    @Enumerated(EnumType.STRING)
    @Column(name = "duration_mode", nullable = false, length = 10)
    private DurationMode durationMode;

    @Column(name = "duration_min", nullable = false)
    private int durationMinutes;

    // 서울 시각. null이면 마감 없음
    @Column(name = "deadline_at")
    private LocalDateTime deadlineAt;

    @Column(name = "origin_chat_room_id")
    private Long originChatRoomId;

    @Column(name = "link_token", nullable = false, length = 32)
    private String linkToken;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private SchedulePollStatus status;

    // 폴링 API가 조회 한 번으로 끝나도록 참여자 수를 여기에 같이 둔다.
    @Column(name = "participant_count", nullable = false)
    private int participantCount;

    @Column(nullable = false)
    private long revision;

    @Column(name = "result_version", nullable = false)
    private int resultVersion;

    @Column(name = "closed_at")
    private LocalDateTime closedAt;

    // 마감 1시간 전 알림을 보낸 시각. 마감을 바꾸면 초기화한다.
    @Column(name = "deadline_reminded_at")
    private LocalDateTime deadlineRemindedAt;

    // 마감 처리를 한 시각. 값이 있으면 다시 처리하지 않는다.
    @Column(name = "deadline_processed_at")
    private LocalDateTime deadlineProcessedAt;

    // 개설자가 정한 후보. 정한 적이 없으면 모두 NULL. 한 번 정하면 바꾸지 않는다.
    // 결과는 만들어진 뒤 바뀌지 않지만, 조회 때 결과 JSON을 다시 읽지 않도록 열·시작·끝을 복사해 둔다.
    @Column(name = "decided_result_version")
    private Integer decidedResultVersion;

    @Column(name = "decided_candidate_rank")
    private Integer decidedCandidateRank;

    // 열 키. 정기면 요일("MON"), 일회성이면 날짜("2026-10-12")
    @Column(name = "decided_key", length = 10)
    private String decidedKey;

    // 하루 시작부터의 분 (range_start_min과 같은 방식, 24:00 → 1440)
    @Column(name = "decided_start_min")
    private Integer decidedStartMinutes;

    @Column(name = "decided_end_min")
    private Integer decidedEndMinutes;

    @Column(name = "decided_at")
    private LocalDateTime decidedAt;

    private SchedulePoll(Member creator, String title, boolean recurring, List<PollDay> days,
                         LocalDate startDate, LocalDate endDate, List<LocalDate> excludedDates,
                         int rangeStartMinutes, int rangeEndMinutes,
                         DurationMode durationMode, int durationMinutes, LocalDateTime deadlineAt,
                         Long originChatRoomId, String linkToken) {
        this.creator = creator;
        this.title = title;
        this.recurring = recurring;
        this.days = joinDays(days);
        this.startDate = recurring ? null : startDate;
        this.endDate = recurring ? null : endDate;
        this.excludedDates = recurring ? null : joinDates(excludedDates);
        this.rangeStartMinutes = rangeStartMinutes;
        this.rangeEndMinutes = rangeEndMinutes;
        this.durationMode = durationMode;
        this.durationMinutes = durationMinutes;
        this.deadlineAt = deadlineAt;
        this.originChatRoomId = originChatRoomId;
        this.linkToken = linkToken;
        this.status = SchedulePollStatus.COLLECTING;
        this.participantCount = 0;
        this.revision = 1;
        this.resultVersion = 0;
    }

    public static SchedulePoll createRecurring(Member creator, String title, List<PollDay> days,
                                               int rangeStartMinutes, int rangeEndMinutes,
                                               DurationMode durationMode, int durationMinutes,
                                               LocalDateTime deadlineAt, Long originChatRoomId, String linkToken) {
        return new SchedulePoll(creator, title, true, days, null, null, null, rangeStartMinutes, rangeEndMinutes,
                durationMode, durationMinutes, deadlineAt, originChatRoomId, linkToken);
    }

    // days가 비었으면 모든 요일, excludedDates가 비었으면 빼는 날 없음
    public static SchedulePoll createOneTime(Member creator, String title, LocalDate startDate, LocalDate endDate,
                                             List<PollDay> days, List<LocalDate> excludedDates,
                                             int rangeStartMinutes, int rangeEndMinutes,
                                             DurationMode durationMode, int durationMinutes,
                                             LocalDateTime deadlineAt, Long originChatRoomId, String linkToken) {
        return new SchedulePoll(creator, title, false, days, startDate, endDate, excludedDates,
                rangeStartMinutes, rangeEndMinutes,
                durationMode, durationMinutes, deadlineAt, originChatRoomId, linkToken);
    }

    // 요일 목록. 일회성에서 요일을 고르지 않았으면 빈 목록(= 모든 요일)
    public List<PollDay> getDays() {
        if (days == null || days.isBlank()) {
            return List.of();
        }
        return Arrays.stream(days.split(",")).map(PollDay::valueOf).toList();
    }

    // 일회성에서 뺀 날짜. 없으면 빈 목록
    public List<LocalDate> getExcludedDates() {
        if (excludedDates == null || excludedDates.isBlank()) {
            return List.of();
        }
        return Arrays.stream(excludedDates.split(",")).map(LocalDate::parse).toList();
    }

    public boolean isClosed() {
        return status == SchedulePollStatus.CLOSED;
    }

    // 마감 시각이 되었는데 아직 끝나지 않은 상태
    public boolean isDeadlinePassed(LocalDateTime now) {
        return !isClosed() && deadlineAt != null && !now.isBefore(deadlineAt);
    }

    public boolean isDeadlineProcessed() {
        return deadlineProcessedAt != null;
    }

    // 마감 때문에 끝나면 끝난 시각은 마감 시각이다(처리 전 조회 응답과 같은 값). 개설자 종료면 지금 시각.
    // 실제로 처리한 시각은 deadlineProcessedAt에 남긴다.
    public void close(LocalDateTime now) {
        changeStatus(SchedulePollStatus.CLOSED);
        this.closedAt = deadlineAt != null && !now.isBefore(deadlineAt) ? deadlineAt : now;
        this.deadlineProcessedAt = now;
    }

    // 마감 변경·해제(null). 1시간 전 알림 기록을 지워 새 마감 기준으로 다시 알림이 가게 한다.
    public void changeDeadline(LocalDateTime deadlineAt) {
        this.deadlineAt = deadlineAt;
        this.deadlineRemindedAt = null;
    }

    // 마감 1시간 전 알림 대상: 안 끝났고, 아직 안 보냈고, 마감까지 1시간 이내(마감 전)
    public boolean isReminderDue(LocalDateTime now) {
        return !isClosed() && deadlineRemindedAt == null && deadlineAt != null
                && now.isBefore(deadlineAt) && !now.isBefore(deadlineAt.minusHours(1));
    }

    public boolean isDecided() {
        return decidedResultVersion != null;
    }

    // 개설자가 정한 후보를 기록한다. 끝난 조율에서만, 한 번만 할 수 있다.
    public void decide(int resultVersion, int candidateRank, String key, int startMinutes, int endMinutes,
                       LocalDateTime now) {
        if (!isClosed()) {
            throw new IllegalStateException("끝난 조율에서만 후보를 정할 수 있습니다.");
        }
        if (isDecided()) {
            throw new IllegalStateException("이미 정한 후보는 바꿀 수 없습니다.");
        }
        this.decidedResultVersion = resultVersion;
        this.decidedCandidateRank = candidateRank;
        this.decidedKey = key;
        this.decidedStartMinutes = startMinutes;
        this.decidedEndMinutes = endMinutes;
        this.decidedAt = now;
    }

    public void markReminded(LocalDateTime now) {
        this.deadlineRemindedAt = now;
    }

    public void increaseRevision() {
        this.revision++;
    }

    // 첫 제출로 참여자가 늘었을 때. 나가기가 없어 줄지 않는다.
    public void addParticipant() {
        this.participantCount++;
    }

    // 결과를 새로 계산했을 때. 결과 번호 +1, 참여자 2명 이상이므로 RESULT_READY
    public int nextResultVersion() {
        changeStatus(SchedulePollStatus.RESULT_READY);
        return ++this.resultVersion;
    }

    // 비었으면 NULL
    private static String joinDays(List<PollDay> days) {
        if (days == null || days.isEmpty()) {
            return null;
        }
        return String.join(",", days.stream().sorted().distinct().map(PollDay::name).toList());
    }

    // 비었으면 NULL. 중복은 하나로, 날짜순
    private static String joinDates(List<LocalDate> dates) {
        if (dates == null || dates.isEmpty()) {
            return null;
        }
        return String.join(",", dates.stream().sorted().distinct().map(LocalDate::toString).toList());
    }

    // 상태는 앞으로만 바뀐다.
    private void changeStatus(SchedulePollStatus next) {
        if (next.ordinal() < this.status.ordinal()) {
            throw new IllegalStateException("조율 상태를 되돌릴 수 없습니다: " + this.status + " → " + next);
        }
        this.status = next;
    }
}
