package kr.inuappcenterportal.inuportal.domain.mockRegistration.service;

import kr.inuappcenterportal.inuportal.domain.course.enums.courseOffering.DayOfWeek;
import kr.inuappcenterportal.inuportal.domain.course.model.Course;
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
import kr.inuappcenterportal.inuportal.domain.timeTable.model.TimeTableItem;
import kr.inuappcenterportal.inuportal.domain.timeTable.repository.TimeTableItemRepository;
import kr.inuappcenterportal.inuportal.domain.timeTable.repository.TimeTableRepository;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyErrorCode;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class MockRegistrationServiceTest {

    @Mock SemesterRepository semesterRepository;
    @Mock MemberRepository memberRepository;
    @Mock CourseOfferingRepository offeringRepository;
    @Mock CourseMeetingRepository meetingRepository;
    @Mock CourseMeetingService meetingService;
    @Mock MockWatchlistRepository watchlistRepository;
    @Mock MockEnrollmentRepository enrollmentRepository;
    @Mock TimeTableRepository timeTableRepository;
    @Mock TimeTableItemRepository timeTableItemRepository;

    @InjectMocks
    MockRegistrationService mockRegistrationService;

    private Member member(Long id) {
        Member m = mock(Member.class);
        lenient().when(m.getId()).thenReturn(id);
        return m;
    }

    private Semester semester(Long id) {
        Semester s = mock(Semester.class);
        lenient().when(s.getId()).thenReturn(id);
        return s;
    }

    private CourseOffering offering(Long id, Semester semester, String courseCode, int credit) {
        Course course = mock(Course.class);
        lenient().when(course.getCourseCode()).thenReturn(courseCode);
        CourseOffering o = mock(CourseOffering.class);
        lenient().when(o.getId()).thenReturn(id);
        lenient().when(o.getSemester()).thenReturn(semester);
        lenient().when(o.getCourse()).thenReturn(course);
        lenient().when(o.getCredit()).thenReturn(credit);
        return o;
    }

    private CourseMeeting meeting(CourseOffering offering, DayOfWeek day, int startH, int startM, int endH, int endM) {
        CourseMeeting m = mock(CourseMeeting.class);
        lenient().when(m.getCourseOffering()).thenReturn(offering);
        lenient().when(m.getDay()).thenReturn(day);
        lenient().when(m.getStartTime()).thenReturn(LocalTime.of(startH, startM));
        lenient().when(m.getEndTime()).thenReturn(LocalTime.of(endH, endM));
        return m;
    }

    @Test
    @DisplayName("수강신청 시 회원 행 비관적 락을 획득하고 정상 저장한다")
    void enroll_acquiresMemberLockAndSaves() {
        Member m = member(1L);
        Semester s = semester(10L);
        CourseOffering target = offering(100L, s, "CS101", 3);

        when(memberRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(m));
        when(semesterRepository.findFirstByStatusOrderByStartDateDesc(SemesterStatus.OPEN)).thenReturn(Optional.of(s));
        when(offeringRepository.findById(100L)).thenReturn(Optional.of(target));
        when(enrollmentRepository.existsByMemberIdAndSemesterIdAndCourseOfferingId(1L, 10L, 100L)).thenReturn(false);
        when(enrollmentRepository.findAllByMemberIdAndSemesterId(1L, 10L)).thenReturn(List.of());

        mockRegistrationService.enroll(m, 100L);

        verify(memberRepository).findByIdForUpdate(1L);
        verify(enrollmentRepository).save(any(MockEnrollment.class));
        verifyNoInteractions(meetingRepository);
    }

    @Test
    @DisplayName("동일 학수번호 다른 분반 수강신청 시 MOCK_ENROLLMENT_SAME_COURSE를 던진다")
    void enroll_sameCourseCode_throws() {
        Member m = member(1L);
        Semester s = semester(10L);
        CourseOffering existingOffering = offering(100L, s, "CS101", 3);
        CourseOffering candidate = offering(101L, s, "CS101", 3);
        MockEnrollment existing = mock(MockEnrollment.class);
        when(existing.getCourseOffering()).thenReturn(existingOffering);

        when(memberRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(m));
        when(semesterRepository.findFirstByStatusOrderByStartDateDesc(SemesterStatus.OPEN)).thenReturn(Optional.of(s));
        when(offeringRepository.findById(101L)).thenReturn(Optional.of(candidate));
        when(enrollmentRepository.existsByMemberIdAndSemesterIdAndCourseOfferingId(1L, 10L, 101L)).thenReturn(false);
        when(enrollmentRepository.findAllByMemberIdAndSemesterId(1L, 10L)).thenReturn(List.of(existing));

        assertThatThrownBy(() -> mockRegistrationService.enroll(m, 101L))
                .isInstanceOf(MyException.class)
                .extracting("errorCode")
                .isEqualTo(MyErrorCode.MOCK_ENROLLMENT_SAME_COURSE);
    }

    @Test
    @DisplayName("24학점을 초과하는 수강신청 시 MOCK_ENROLLMENT_CREDIT_LIMIT을 던진다")
    void enroll_exceedsCreditLimit_throws() {
        Member m = member(1L);
        Semester s = semester(10L);
        List<MockEnrollment> existing = IntStream.range(0, 7)
                .mapToObj(i -> {
                    CourseOffering o = offering(200L + i, s, "CS" + i, 3);
                    MockEnrollment e = mock(MockEnrollment.class);
                    when(e.getCourseOffering()).thenReturn(o);
                    return e;
                })
                .toList();
        CourseOffering candidate = offering(300L, s, "CS999", 4);

        when(memberRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(m));
        when(semesterRepository.findFirstByStatusOrderByStartDateDesc(SemesterStatus.OPEN)).thenReturn(Optional.of(s));
        when(offeringRepository.findById(300L)).thenReturn(Optional.of(candidate));
        when(enrollmentRepository.existsByMemberIdAndSemesterIdAndCourseOfferingId(1L, 10L, 300L)).thenReturn(false);
        when(enrollmentRepository.findAllByMemberIdAndSemesterId(1L, 10L)).thenReturn(existing);

        assertThatThrownBy(() -> mockRegistrationService.enroll(m, 300L))
                .isInstanceOf(MyException.class)
                .extracting("errorCode")
                .isEqualTo(MyErrorCode.MOCK_ENROLLMENT_CREDIT_LIMIT);
    }

    @Test
    @DisplayName("시간표 충돌 검증은 배치 조회 1회로 수행되고 겹치면 MOCK_SCHEDULE_CONFLICT를 던진다")
    void enroll_scheduleConflict_usesBatchLookup() {
        Member m = member(1L);
        Semester s = semester(10L);
        CourseOffering o1 = offering(1L, s, "A", 3);
        CourseOffering o2 = offering(2L, s, "B", 3);
        CourseOffering candidate = offering(3L, s, "C", 3);
        MockEnrollment e1 = mock(MockEnrollment.class);
        MockEnrollment e2 = mock(MockEnrollment.class);
        when(e1.getCourseOffering()).thenReturn(o1);
        when(e2.getCourseOffering()).thenReturn(o2);

        when(memberRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(m));
        when(semesterRepository.findFirstByStatusOrderByStartDateDesc(SemesterStatus.OPEN)).thenReturn(Optional.of(s));
        when(offeringRepository.findById(3L)).thenReturn(Optional.of(candidate));
        when(enrollmentRepository.existsByMemberIdAndSemesterIdAndCourseOfferingId(1L, 10L, 3L)).thenReturn(false);
        when(enrollmentRepository.findAllByMemberIdAndSemesterId(1L, 10L)).thenReturn(List.of(e1, e2));
        CourseMeeting m1 = meeting(o1, DayOfWeek.MONDAY, 9, 0, 10, 15);
        CourseMeeting m2 = meeting(o2, DayOfWeek.TUESDAY, 11, 0, 12, 0);
        CourseMeeting m3 = meeting(candidate, DayOfWeek.MONDAY, 10, 0, 11, 30);
        when(meetingRepository.findAllByCourseOfferingIdIn(anyList())).thenReturn(List.of(m1, m2, m3));

        assertThatThrownBy(() -> mockRegistrationService.enroll(m, 3L))
                .isInstanceOf(MyException.class)
                .extracting("errorCode")
                .isEqualTo(MyErrorCode.MOCK_SCHEDULE_CONFLICT);

        verify(meetingRepository, times(1)).findAllByCourseOfferingIdIn(anyList());
        verify(meetingRepository, never()).findAllByCourseOfferingId(anyLong());
    }

    @Test
    @DisplayName("대표 시간표 가져오기 시 self-invocation 없이 추가/스킵 사유를 집계한다")
    void importPrimaryTimetable_tracksAddedAndSkipped() {
        Member m = member(1L);
        Semester s = semester(10L);
        TimeTable tt = mock(TimeTable.class);
        when(tt.getId()).thenReturn(50L);
        when(tt.getTimeTableName()).thenReturn("내 시간표");

        CourseOffering o1 = offering(1L, s, "CS1", 3);
        CourseOffering oDup = offering(1L, s, "CS1", 3);
        CourseOffering o2 = offering(2L, s, "CS2", 3);

        TimeTableItem item1 = mock(TimeTableItem.class);
        when(item1.getType()).thenReturn(TimeTableItemType.COURSE);
        when(item1.getCourseOffering()).thenReturn(o1);
        TimeTableItem item2 = mock(TimeTableItem.class);
        when(item2.getType()).thenReturn(TimeTableItemType.COURSE);
        when(item2.getCourseOffering()).thenReturn(oDup);
        TimeTableItem item3 = mock(TimeTableItem.class);
        when(item3.getType()).thenReturn(TimeTableItemType.COURSE);
        when(item3.getCourseOffering()).thenReturn(o2);

        when(memberRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(m));
        when(semesterRepository.findFirstByStatusOrderByStartDateDesc(SemesterStatus.OPEN)).thenReturn(Optional.of(s));
        when(timeTableRepository.findByMemberIdAndSemesterIdAndIsPrimaryTrue(1L, 10L)).thenReturn(Optional.of(tt));
        when(watchlistRepository.findAllByMemberIdAndSemesterId(1L, 10L)).thenReturn(List.of());
        when(timeTableItemRepository.findAllByTimeTableId(50L)).thenReturn(List.of(item1, item2, item3));
        when(meetingRepository.findAllByCourseOfferingIdIn(anyList())).thenReturn(List.of());

        TimetableImportResponseDto result = mockRegistrationService.importPrimaryTimetable(m);

        assertThat(result.addedCount()).isEqualTo(2);
        assertThat(result.skippedCount()).isEqualTo(1);
        assertThat(result.skippedItems()).hasSize(1);
        assertThat(result.skippedItems().get(0).reason()).isEqualTo(MyErrorCode.MOCK_WATCHLIST_DUPLICATE.name());
        verify(watchlistRepository, times(1)).saveAll(anyList());
    }

    @Test
    @DisplayName("장바구니가 10개 이상이면 MOCK_WATCHLIST_LIMIT을 던진다")
    void addWatchlist_limitExceeded_throws() {
        Member m = member(1L);
        Semester s = semester(10L);
        List<MockWatchlistItem> existing = IntStream.range(0, 10)
                .mapToObj(i -> {
                    CourseOffering o = offering(100L + i, s, "W" + i, 2);
                    MockWatchlistItem w = mock(MockWatchlistItem.class);
                    when(w.getCourseOffering()).thenReturn(o);
                    return w;
                })
                .toList();
        CourseOffering candidate = offering(999L, s, "W999", 2);

        when(memberRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(m));
        when(semesterRepository.findFirstByStatusOrderByStartDateDesc(SemesterStatus.OPEN)).thenReturn(Optional.of(s));
        when(offeringRepository.findById(999L)).thenReturn(Optional.of(candidate));
        when(watchlistRepository.findAllByMemberIdAndSemesterId(1L, 10L)).thenReturn(existing);

        assertThatThrownBy(() -> mockRegistrationService.addWatchlist(m, 999L))
                .isInstanceOf(MyException.class)
                .extracting("errorCode")
                .isEqualTo(MyErrorCode.MOCK_WATCHLIST_LIMIT);
    }

    @Test
    @DisplayName("대표 시간표 가져오기 시 타 학기·시간 충돌·10과목 초과 사유를 각각 기록한다")
    void importPrimaryTimetable_recordsSemesterConflictAndLimitSkips() {
        Member m = member(1L);
        Semester open = semester(10L);
        Semester other = semester(99L);
        TimeTable tt = mock(TimeTable.class);
        when(tt.getId()).thenReturn(70L);
        when(tt.getTimeTableName()).thenReturn("풀시간표");

        List<CourseOffering> validOfferings = IntStream.range(0, 11)
                .mapToObj(i -> offering(100L + i, open, "CS" + i, 2))
                .toList();
        CourseOffering otherSemOffering = offering(500L, other, "OLD1", 2);
        CourseOffering conflictOffering = offering(501L, open, "CONF1", 2);

        CourseMeeting mFirst = meeting(validOfferings.get(0), DayOfWeek.MONDAY, 9, 0, 10, 0);
        CourseMeeting mConflict = meeting(conflictOffering, DayOfWeek.MONDAY, 9, 30, 10, 30);

        List<TimeTableItem> items = new java.util.ArrayList<>();
        items.add(courseItem(otherSemOffering));
        for (CourseOffering o : validOfferings.subList(0, 10)) {
            items.add(courseItem(o));
        }
        items.add(courseItem(conflictOffering));
        items.add(courseItem(validOfferings.get(10)));

        when(memberRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(m));
        when(semesterRepository.findFirstByStatusOrderByStartDateDesc(SemesterStatus.OPEN)).thenReturn(Optional.of(open));
        when(timeTableRepository.findByMemberIdAndSemesterIdAndIsPrimaryTrue(1L, 10L)).thenReturn(Optional.of(tt));
        when(watchlistRepository.findAllByMemberIdAndSemesterId(1L, 10L)).thenReturn(List.of());
        when(timeTableItemRepository.findAllByTimeTableId(70L)).thenReturn(items);
        when(meetingRepository.findAllByCourseOfferingIdIn(anyList())).thenReturn(List.of(mFirst, mConflict));

        TimetableImportResponseDto result = mockRegistrationService.importPrimaryTimetable(m);

        assertThat(result.addedCount()).isEqualTo(10);
        assertThat(result.skippedCount()).isEqualTo(3);
        assertThat(result.skippedItems())
                .extracting(TimetableImportResponseDto.SkippedItem::reason)
                .containsExactly(
                        MyErrorCode.NO_MATCH_SEMESTER.name(),
                        MyErrorCode.MOCK_WATCHLIST_LIMIT.name(),
                        MyErrorCode.MOCK_WATCHLIST_LIMIT.name()
                );
    }

    private TimeTableItem courseItem(CourseOffering offering) {
        TimeTableItem item = mock(TimeTableItem.class);
        when(item.getType()).thenReturn(TimeTableItemType.COURSE);
        when(item.getCourseOffering()).thenReturn(offering);
        return item;
    }
}
