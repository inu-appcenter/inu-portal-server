package kr.inuappcenterportal.inuportal.domain.mockRegistration.service;

import kr.inuappcenterportal.inuportal.domain.course.dto.courseMeeting.CourseMeetingResponseDto;
import kr.inuappcenterportal.inuportal.domain.course.dto.courseOffering.CourseOfferingResponseDto;
import kr.inuappcenterportal.inuportal.domain.course.model.CourseMeeting;
import kr.inuappcenterportal.inuportal.domain.course.model.CourseOffering;
import kr.inuappcenterportal.inuportal.domain.course.repository.CourseMeetingRepository;
import kr.inuappcenterportal.inuportal.domain.course.repository.CourseOfferingRepository;
import kr.inuappcenterportal.inuportal.domain.course.service.CourseMeetingService;
import kr.inuappcenterportal.inuportal.domain.member.model.Member;
import kr.inuappcenterportal.inuportal.domain.member.repository.MemberRepository;
import kr.inuappcenterportal.inuportal.domain.mockRegistration.dto.TimetableImportResponseDto;
import kr.inuappcenterportal.inuportal.domain.mockRegistration.model.MockEnrollment;
import kr.inuappcenterportal.inuportal.domain.mockRegistration.model.MockWatchlistItem;
import kr.inuappcenterportal.inuportal.domain.mockRegistration.repository.MockEnrollmentRepository;
import kr.inuappcenterportal.inuportal.domain.mockRegistration.repository.MockWatchlistRepository;
import kr.inuappcenterportal.inuportal.domain.semester.enums.SemesterStatus;
import kr.inuappcenterportal.inuportal.domain.semester.model.Semester;
import kr.inuappcenterportal.inuportal.domain.semester.repository.SemesterRepository;
import kr.inuappcenterportal.inuportal.domain.timeTable.enums.TimeTableItemType;
import kr.inuappcenterportal.inuportal.domain.timeTable.model.TimeTable;
import kr.inuappcenterportal.inuportal.domain.timeTable.repository.TimeTableItemRepository;
import kr.inuappcenterportal.inuportal.domain.timeTable.repository.TimeTableRepository;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyErrorCode;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class MockRegistrationService {
    private static final int WATCHLIST_LIMIT = 10;
    private static final int CREDIT_LIMIT = 24;
    private final SemesterRepository semesterRepository;
    private final MemberRepository memberRepository;
    private final CourseOfferingRepository offeringRepository;
    private final CourseMeetingRepository meetingRepository;
    private final CourseMeetingService meetingService;
    private final MockWatchlistRepository watchlistRepository;
    private final MockEnrollmentRepository enrollmentRepository;
    private final TimeTableRepository timeTableRepository;
    private final TimeTableItemRepository timeTableItemRepository;

    public List<CourseOfferingResponseDto> getWatchlist(Member member) {
        Semester semester = openSemester();
        return toResponses(watchlistRepository.findAllByMemberIdAndSemesterId(member.getId(), semester.getId()).stream()
                .map(MockWatchlistItem::getCourseOffering).toList());
    }

    public List<CourseOfferingResponseDto> getEnrollments(Member member) {
        Semester semester = openSemester();
        return toResponses(enrollmentRepository.findAllByMemberIdAndSemesterId(member.getId(), semester.getId()).stream()
                .map(MockEnrollment::getCourseOffering).toList());
    }

    @Transactional
    public void addWatchlist(Member member, Long offeringId) {
        lockMember(member);
        Semester semester = openSemester();
        CourseOffering offering = offering(semester, offeringId);
        List<CourseOffering> existing = watchlistRepository.findAllByMemberIdAndSemesterId(member.getId(), semester.getId()).stream()
                .map(MockWatchlistItem::getCourseOffering).toList();
        validateWatchlistCandidate(existing, offering);
        watchlistRepository.save(MockWatchlistItem.create(member, semester, offering));
    }

    @Transactional
    public void removeWatchlist(Member member, Long offeringId) {
        Semester semester = openSemester();
        MockWatchlistItem item = watchlistRepository.findByMemberIdAndSemesterIdAndCourseOfferingId(member.getId(), semester.getId(), offeringId)
                .orElseThrow(() -> new MyException(MyErrorCode.MOCK_WATCHLIST_NOT_FOUND));
        watchlistRepository.delete(item);
    }

    @Transactional
    public void enroll(Member member, Long offeringId) {
        lockMember(member);
        Semester semester = openSemester();
        CourseOffering offering = offering(semester, offeringId);
        if (enrollmentRepository.existsByMemberIdAndSemesterIdAndCourseOfferingId(member.getId(), semester.getId(), offeringId))
            throw new MyException(MyErrorCode.MOCK_ENROLLMENT_DUPLICATE);
        List<CourseOffering> existing = enrollmentRepository.findAllByMemberIdAndSemesterId(member.getId(), semester.getId()).stream()
                .map(MockEnrollment::getCourseOffering).toList();
        if (existing.stream().anyMatch(item -> sameCourse(item, offering)))
            throw new MyException(MyErrorCode.MOCK_ENROLLMENT_SAME_COURSE);
        int credits = existing.stream().mapToInt(item -> Optional.ofNullable(item.getCredit()).orElse(0)).sum();
        if (credits + Optional.ofNullable(offering.getCredit()).orElse(0) > CREDIT_LIMIT)
            throw new MyException(MyErrorCode.MOCK_ENROLLMENT_CREDIT_LIMIT);
        validateNoConflict(existing, offering);
        enrollmentRepository.save(MockEnrollment.create(member, semester, offering));
    }

    @Transactional
    public void cancelEnrollment(Member member, Long offeringId) {
        Semester semester = openSemester();
        MockEnrollment item = enrollmentRepository.findByMemberIdAndSemesterIdAndCourseOfferingId(member.getId(), semester.getId(), offeringId)
                .orElseThrow(() -> new MyException(MyErrorCode.MOCK_ENROLLMENT_NOT_FOUND));
        enrollmentRepository.delete(item);
    }

    @Transactional
    public TimetableImportResponseDto importPrimaryTimetable(Member member) {
        lockMember(member);
        Semester semester = openSemester();
        TimeTable timetable = timeTableRepository.findByMemberIdAndSemesterIdAndIsPrimaryTrue(member.getId(), semester.getId())
                .orElseThrow(() -> new MyException(MyErrorCode.PRIMARY_TIMETABLE_NOT_FOUND));
        List<Long> added = new ArrayList<>();
        List<TimetableImportResponseDto.SkippedItem> skipped = new ArrayList<>();
        // 대표 시간표를 모의 장바구니의 기준 상태로 사용한다.
        // 기존 항목을 먼저 비워야 시간표에서 삭제한 과목도 장바구니에서 함께 제거된다.
        watchlistRepository.deleteAll(watchlistRepository.findAllByMemberIdAndSemesterId(member.getId(), semester.getId()));
        watchlistRepository.flush();
        List<CourseOffering> workingOfferings = new ArrayList<>();
        List<MockWatchlistItem> itemsToSave = new ArrayList<>();
        timeTableItemRepository.findAllByTimeTableId(timetable.getId()).stream()
                .filter(item -> item.getType() == TimeTableItemType.COURSE && item.getCourseOffering() != null)
                .forEach(item -> {
                    CourseOffering candidate = item.getCourseOffering();
                    Long offeringId = candidate.getId();
                    try {
                        if (candidate.getSemester() == null
                                || !Objects.equals(candidate.getSemester().getId(), semester.getId())) {
                            throw new MyException(MyErrorCode.NO_MATCH_SEMESTER);
                        }
                        validateWatchlistCandidate(workingOfferings, candidate);
                        workingOfferings.add(candidate);
                        itemsToSave.add(MockWatchlistItem.create(member, semester, candidate));
                        added.add(offeringId);
                    } catch (MyException exception) {
                        skipped.add(new TimetableImportResponseDto.SkippedItem(offeringId, exception.getErrorCode().name()));
                    }
                });
        if (!itemsToSave.isEmpty()) {
            watchlistRepository.saveAll(itemsToSave);
        }
        return new TimetableImportResponseDto(timetable.getId(), timetable.getTimeTableName(), added.size(), skipped.size(), added, skipped);
    }

    private void lockMember(Member member) {
        memberRepository.findByIdForUpdate(member.getId())
                .orElseThrow(() -> new MyException(MyErrorCode.USER_NOT_FOUND));
    }

    private void validateWatchlistCandidate(List<CourseOffering> existing, CourseOffering candidate) {
        if (existing.stream().anyMatch(item -> Objects.equals(item.getId(), candidate.getId()))) {
            throw new MyException(MyErrorCode.MOCK_WATCHLIST_DUPLICATE);
        }
        if (existing.size() >= WATCHLIST_LIMIT) {
            throw new MyException(MyErrorCode.MOCK_WATCHLIST_LIMIT);
        }
        validateNoConflict(existing, candidate);
    }

    private Semester openSemester() {
        return semesterRepository.findFirstByStatusOrderByStartDateDesc(SemesterStatus.OPEN)
                .orElseThrow(() -> new MyException(MyErrorCode.MOCK_REGISTRATION_NOT_OPEN));
    }
    private CourseOffering offering(Semester semester, Long id) {
        CourseOffering offering = offeringRepository.findById(id).orElseThrow(() -> new MyException(MyErrorCode.COURSE_OFFERING_NOT_FOUND));
        if (!offering.getSemester().getId().equals(semester.getId())) throw new MyException(MyErrorCode.NO_MATCH_SEMESTER);
        return offering;
    }
    private boolean sameCourse(CourseOffering left, CourseOffering right) {
        String leftCode = left.getCourse().getCourseCode();
        String rightCode = right.getCourse().getCourseCode();
        return leftCode != null && leftCode.equals(rightCode);
    }
    private void validateNoConflict(List<CourseOffering> existing, CourseOffering candidate) {
        if (existing.isEmpty()) {
            return;
        }
        List<Long> targetIds = new ArrayList<>(existing.size() + 1);
        for (CourseOffering item : existing) {
            targetIds.add(item.getId());
        }
        targetIds.add(candidate.getId());
        Map<Long, List<CourseMeeting>> meetingsByOfferingId = meetingRepository.findAllByCourseOfferingIdIn(targetIds).stream()
                .collect(Collectors.groupingBy(item -> item.getCourseOffering().getId()));
        List<CourseMeeting> candidateMeetings = meetingsByOfferingId.getOrDefault(candidate.getId(), List.of());
        if (candidateMeetings.isEmpty()) {
            return;
        }
        for (CourseOffering item : existing) {
            List<CourseMeeting> existingMeetings = meetingsByOfferingId.getOrDefault(item.getId(), List.of());
            for (CourseMeeting left : candidateMeetings) {
                for (CourseMeeting right : existingMeetings) {
                    if (left.getDay() == right.getDay() && left.getStartTime() != null && left.getEndTime() != null
                            && right.getStartTime() != null && right.getEndTime() != null
                            && left.getStartTime().isBefore(right.getEndTime()) && left.getEndTime().isAfter(right.getStartTime())) {
                        throw new MyException(MyErrorCode.MOCK_SCHEDULE_CONFLICT);
                    }
                }
            }
        }
    }
    private static final List<String> ISU_ORDER = List.of(
            "공통필수", "공통선택", "교양필수", "기초교양", "기초과학", "교양선택", "핵심교양", "심화교양",
            "전공기초", "전공필수", "전공핵심", "전공선택", "전공심화", "전공선수", "선수", "교직선수",
            "교직", "부전공", "복수전공", "연계전공", "군사학", "일반선택", "논문", "융합전공"
    );

    private List<CourseOfferingResponseDto> toResponses(List<CourseOffering> offerings) {
        if (offerings.isEmpty()) {
            return List.of();
        }
        List<CourseOffering> sorted = offerings.stream().sorted(Comparator
                .comparingInt((CourseOffering item) -> isuOrder(item.getIsuNameRaw()))
                .thenComparing(item -> nullSafe(item.getSubjectNumber()))
                .thenComparing(CourseOffering::getId)).toList();
        Map<Long, List<CourseMeeting>> meetings = meetingRepository.findAllByCourseOfferingIdIn(sorted.stream().map(CourseOffering::getId).toList()).stream()
                .collect(Collectors.groupingBy(item -> item.getCourseOffering().getId()));
        return sorted.stream().map(item -> CourseOfferingResponseDto.from(item,
                meetingService.mergeContinuousMeetings(meetings.getOrDefault(item.getId(), List.of())), false)).toList();
    }
    private int isuOrder(String isuName) {
        if (isuName == null) return Integer.MAX_VALUE;
        int index = ISU_ORDER.indexOf(isuName);
        return index < 0 ? Integer.MAX_VALUE : index;
    }
    private String nullSafe(String value) { return value == null ? "" : value; }
}
