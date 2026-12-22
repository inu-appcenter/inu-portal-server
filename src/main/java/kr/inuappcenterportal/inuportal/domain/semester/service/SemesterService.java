package kr.inuappcenterportal.inuportal.domain.semester.service;

import kr.inuappcenterportal.inuportal.domain.course.repository.CourseOfferingRepository;
import kr.inuappcenterportal.inuportal.domain.schedule.model.Schedule;
import kr.inuappcenterportal.inuportal.domain.schedule.repository.ScheduleRepository;
import kr.inuappcenterportal.inuportal.domain.semester.dto.SemesterResponseDto;
import kr.inuappcenterportal.inuportal.domain.semester.enums.SemesterStatus;
import kr.inuappcenterportal.inuportal.domain.semester.enums.SemesterTerm;
import kr.inuappcenterportal.inuportal.domain.semester.model.Semester;
import kr.inuappcenterportal.inuportal.domain.semester.repository.SemesterRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
public class SemesterService {

    // 이보다 이전 연도의 학기는 오래된 데이터라 목록 조회에서 제외
    private static final int MIN_VISIBLE_YEAR = 2020;
    // 학기 끝의 보강주간. 학기 중 하루짜리 "보강일"과 구분하려고 "보강주간"으로 찾는다.
    private static final String MAKEUP_WEEK_KEYWORD = "보강주간";
    private final SemesterRepository semesterRepository;
    private final ScheduleRepository scheduleRepository;
    private final CourseOfferingRepository courseOfferingRepository;
    private final Clock clock;

    /**
     * 만들어진 학기 조회 메서드
     */
    @Transactional(readOnly = true)
    public List<SemesterResponseDto> getSemesters() {
        Long currentSemesterId = resolveCurrentSemester()
                .map(Semester::getId)
                .orElse(null);

        return semesterRepository.findAllByYearGreaterThanEqual(MIN_VISIBLE_YEAR)
                .stream()
                .sorted(Comparator
                        .comparingInt((Semester semester) -> statusOrder(semester.getStatus()))
                        .thenComparing(Semester::getYear, Comparator.reverseOrder())
                        .thenComparingInt(semester -> termOrderDescending(semester.getTerm())))
                .map(semester -> SemesterResponseDto.from(
                        semester,
                        semester.getId() != null && semester.getId().equals(currentSemesterId)
                ))
                .toList();
    }

    /**
     * 현재 수업이 진행 중인 학기를 우선 반환하고, 방학 등 공백기에는 OPEN 중 최신 학기로 폴백한다.
     */
    @Transactional(readOnly = true)
    public Optional<Semester> resolveCurrentSemester() {
        LocalDate today = LocalDate.now(clock);
        List<Semester> all = semesterRepository.findAllByOrderByStartDateDesc();

        return findInSession(all, today)
                .or(() -> all.stream()
                        .filter(s -> s.getStatus() == SemesterStatus.OPEN)
                        .findFirst())
                .or(() -> all.stream().findFirst());
    }

    /**
     * 오늘이 학기 수업 기간 안에 있을 때만 그 학기를 반환한다. 방학 등 공백기에는 비어 있다.
     * {@link #resolveCurrentSemester()}와 달리 폴백하지 않으므로, 수업 알림처럼 학기 중에만 해야 하는 일에 쓴다.
     *
     * <p>학기 종료일(다음 계절학기 개강 전날)에는 보강주간이 들어 있다. 학사일정에 그 학기의 보강주간이 있으면
     * 보강주간 시작일부터는 수업 기간이 아닌 것으로 본다. 학기 자체의 기간과 상태는 바꾸지 않는다.
     */
    @Transactional(readOnly = true)
    public Optional<Semester> findSemesterInSession() {
        LocalDate today = LocalDate.now(clock);
        return findInSession(semesterRepository.findAllByOrderByStartDateDesc(), today)
                .filter(semester -> !isInMakeupWeek(semester, today));
    }

    private boolean isInMakeupWeek(Semester semester, LocalDate today) {
        return scheduleRepository.findAcademicSemesterSchedules(
                        semester.getStartDate(),
                        semester.getEndDate(),
                        MAKEUP_WEEK_KEYWORD,
                        MAKEUP_WEEK_KEYWORD
                ).stream()
                .map(Schedule::getStartDate)
                .filter(Objects::nonNull)
                .anyMatch(makeupStart -> !today.isBefore(makeupStart));
    }

    private Optional<Semester> findInSession(List<Semester> semesters, LocalDate today) {
        return semesters.stream()
                .filter(s -> s.getStartDate() != null && s.getEndDate() != null)
                .filter(s -> !today.isBefore(s.getStartDate()) && !today.isAfter(s.getEndDate()))
                .findFirst();
    }

    // 상태 기준 정렬
    private int statusOrder(SemesterStatus status) {
        return switch (status) {
            case OPEN -> 0;
            case CLOSED -> 1;
            case UPCOMING -> 2;
        };
    }

    // 학기 기준 정렬
    private int termOrderDescending(SemesterTerm term) {
        return switch (term) {
            case WINTER -> 1;
            case SECOND -> 2;
            case SUMMER -> 3;
            case FIRST -> 4;
        };
    }

    /**
     * 년도 동기화 메서드
     */
    @Transactional
    public void syncSemestersByYear() {
        int year = LocalDate.now(clock).getYear();

        syncSemesters(year);
        log.info("학기 동기화 성공");
    }


    /**
     * 각 학기의 시작일 동기화 메서드
     */
    private void syncSemesters(int year) {
        LocalDate yearStart = LocalDate.of(year, 1, 1);
        LocalDate yearEnd = LocalDate.of(year, 12, 31);

        List<Schedule> semesterStartCandidates =
                scheduleRepository.findAcademicSemesterSchedules(
                        yearStart,
                        yearEnd,
                        "개강",
                        "계절학기"
                );

        // 학사일정 크롤링한 데이터에서 파싱
        Optional<Schedule> firstSemesterStart = findScheduleContaining(semesterStartCandidates, "1학기");
        Optional<Schedule> secondSemesterStart = findScheduleContaining(semesterStartCandidates, "2학기");
        Optional<Schedule> summerSemesterStart = findScheduleContaining(semesterStartCandidates, "하계");
        Optional<Schedule> winterSemesterStart = findScheduleContaining(semesterStartCandidates, "동계");

        // 학기 생성
        createSemester(year, SemesterTerm.FIRST, firstSemesterStart, summerSemesterStart, winterSemesterStart);
        createSemester(year, SemesterTerm.SECOND, secondSemesterStart, summerSemesterStart, winterSemesterStart);
        createSemester(year, SemesterTerm.SUMMER, summerSemesterStart, summerSemesterStart, winterSemesterStart);
        createSemester(year, SemesterTerm.WINTER, winterSemesterStart, summerSemesterStart, winterSemesterStart);
    }

    // 파싱한 데이터에서 키워드로 찾기
    private Optional<Schedule> findScheduleContaining(List<Schedule> schedules, String keyword) {
        return schedules.stream()
                .filter(schedule -> schedule.getContent() != null)
                .filter(schedule -> schedule.getContent().contains(keyword))
                .findFirst();
    }


    /**
     * 학기 생성 및 저장 메서드
     */
    private void createSemester(
            Integer year,
            SemesterTerm term,
            Optional<Schedule> semesterSchedule,
            Optional<Schedule> summerSemesterStart,
            Optional<Schedule> winterSemesterStart
    ) {
        if (semesterSchedule.isEmpty()) {
            return;
        }

        LocalDate startDate = semesterSchedule.get().getStartDate(); // 학기 시작일

        LocalDate endDate = calculateEndDate( // 학기 종료일
                term,
                semesterSchedule,
                summerSemesterStart,
                winterSemesterStart
        );

        if (endDate == null) {
            return;
        }

        LocalDate today = LocalDate.now(clock);

        // 정규학기 종료일은 계절학기 시작일 기준으로 계산
        // 계절학기 종료일은 학사일정의 endDate 그대로 사용
        Optional<Semester> existing = semesterRepository.findByYearAndTerm(year, term);
        boolean hasCourseOfferings = existing
                .map(semester -> semester.getId() != null && courseOfferingRepository.existsBySemesterId(semester.getId()))
                .orElse(false);

        // 학기 상태 계산
        SemesterStatus status = calculateStatus(startDate, endDate, today, hasCourseOfferings);

        if (existing.isPresent()) {
            existing.get().updatePeriodAndStatus(startDate, endDate, status);
        } else {
            semesterRepository.save(
                    Semester.create(year, term, status, startDate, endDate)
            );
        }
    }

    /**
     * 각 학기의 종료일 계산 메서드
     */
    private LocalDate calculateEndDate(
            SemesterTerm term,
            Optional<Schedule> semesterSchedule,
            Optional<Schedule> summerSemesterStart,
            Optional<Schedule> winterSemesterStart
    ) {
        // 1학기 종료일은 여름 계절학기 시작 하루 전
        if (term == SemesterTerm.FIRST) {
            return summerSemesterStart
                    .map(schedule -> schedule.getStartDate().minusDays(1))
                    .orElse(null);
        }

        // 2학기 종료일은 겨울 계절학기 시작 하루 전
        if (term == SemesterTerm.SECOND) {
            return winterSemesterStart
                    .map(schedule -> schedule.getStartDate().minusDays(1))
                    .orElse(null);
        }

        // 계절학기는 학사일정에 저장된 종료일을 그대로 사용
        if (term == SemesterTerm.SUMMER || term == SemesterTerm.WINTER) {
            return semesterSchedule
                    .map(Schedule::getEndDate)
                    .orElse(null);
        }

        return null;
    }

    /**
     * 학기 상태 변경 메서드
     */
    @Transactional
    public void updateSemesterStatus() {
        LocalDate today = LocalDate.now(clock);

        List<Semester> semesters = semesterRepository.findAll();

        for (Semester semester : semesters) {
            boolean hasCourseOfferings = semester.getId() != null
                    && courseOfferingRepository.existsBySemesterId(semester.getId());
            SemesterStatus status = calculateStatus(
                    semester.getStartDate(),
                    semester.getEndDate(),
                    today,
                    hasCourseOfferings
            );

            semester.updateStatus(status);
        }
    }

    /**
     * 학기 상태 계산 메서드
     * - 종료일 이후: CLOSED
     * - 개설 강의가 동기화되었거나 개강일이 도래한 경우: OPEN
     * - 그 외: UPCOMING
     */
    private SemesterStatus calculateStatus(
            LocalDate startDate,
            LocalDate endDate,
            LocalDate today,
            boolean hasCourseOfferings
    ) {
        if (endDate != null && today.isAfter(endDate)) {
            return SemesterStatus.CLOSED;
        }

        if (hasCourseOfferings || !today.isBefore(startDate)) {
            return SemesterStatus.OPEN;
        }

        return SemesterStatus.UPCOMING;
    }
}
