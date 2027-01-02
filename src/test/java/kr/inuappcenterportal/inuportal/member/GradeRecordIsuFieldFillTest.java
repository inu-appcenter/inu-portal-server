package kr.inuappcenterportal.inuportal.member;

import jakarta.persistence.EntityManager;
import kr.inuappcenterportal.inuportal.domain.course.model.Course;
import kr.inuappcenterportal.inuportal.domain.course.model.CourseOffering;
import kr.inuappcenterportal.inuportal.domain.course.repository.CourseOfferingRepository;
import kr.inuappcenterportal.inuportal.domain.department.enums.College;
import kr.inuappcenterportal.inuportal.domain.department.enums.Department;
import kr.inuappcenterportal.inuportal.domain.member.dto.GradeRecordRequestDto;
import kr.inuappcenterportal.inuportal.domain.member.dto.GradeRecordResponseDto;
import kr.inuappcenterportal.inuportal.domain.member.dto.GradeRecordSaveRequestDto;
import kr.inuappcenterportal.inuportal.domain.member.model.Member;
import kr.inuappcenterportal.inuportal.domain.member.repository.MemberRepository;
import kr.inuappcenterportal.inuportal.domain.member.service.GradeRecordService;
import kr.inuappcenterportal.inuportal.domain.semester.enums.SemesterStatus;
import kr.inuappcenterportal.inuportal.domain.semester.enums.SemesterTerm;
import kr.inuappcenterportal.inuportal.domain.semester.model.Semester;
import kr.inuappcenterportal.inuportal.domain.semester.repository.SemesterRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 성적 저장 시 비어 있는 이수영역을 개설강의로 채우는 동작 (#639).
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("test")
@Import(GradeRecordService.class)
class GradeRecordIsuFieldFillTest {

    @Autowired
    private GradeRecordService gradeRecordService;
    @Autowired
    private MemberRepository memberRepository;
    @Autowired
    private SemesterRepository semesterRepository;
    @Autowired
    private EntityManager em;
    @SpyBean
    private CourseOfferingRepository courseOfferingRepository;

    private Long memberId;
    private Semester spring;
    private Semester fall;
    private Course course;

    @BeforeEach
    void setUp() {
        memberId = memberRepository.save(Member.builder()
                .studentId("202112345")
                .roles(List.of("ROLE_USER"))
                .build()).getId();
        spring = semesterRepository.save(Semester.create(2021, SemesterTerm.FIRST, SemesterStatus.CLOSED,
                LocalDate.of(2021, 3, 2), LocalDate.of(2021, 6, 21)));
        fall = semesterRepository.save(Semester.create(2021, SemesterTerm.SECOND, SemesterStatus.CLOSED,
                LocalDate.of(2021, 9, 1), LocalDate.of(2021, 12, 21)));
        course = Course.createFromCrawler("테스트과목", Department.COMPUTER_ENGINEERING,
                College.COLLEGE_OF_INFORMATION_TECHNOLOGY);
        em.persist(course);
    }

    private void offering(Semester semester, String subjectNumber, String isuName, String isuFldName) {
        em.persist(CourseOffering.create(
                null, subjectNumber, null, null, null, null, null, null,
                null, isuName, null, isuFldName,
                null, null, null, null, null, null, null, null, null, null,
                course, semester, null, 3, null, null));
    }

    private GradeRecordRequestDto record(String courseCode, String isuName, String isuFldName) {
        return new GradeRecordRequestDto(
                courseCode, "과목" + courseCode, 3, "A0", false, false, isuName, isuFldName);
    }

    /** 저장한 뒤 DB에서 다시 읽은 값으로 확인한다. */
    private GradeRecordResponseDto save(GradeRecordRequestDto record) {
        em.flush();
        gradeRecordService.replaceGradeRecord(
                new GradeRecordSaveRequestDto(2021, SemesterTerm.FIRST, List.of(record)), memberId);
        em.clear();
        return gradeRecordService.getGradeRecord(memberId, 2021, SemesterTerm.FIRST).get(0);
    }

    @Test
    @DisplayName("분반이 여러 개여도 이수영역이 한 가지면 채우고 이수구분은 바꾸지 않는다")
    void singleField_filled() {
        offering(spring, "0004323001", "교양필수", "INU핵심창의융합");
        offering(spring, "0004323002", "교양필수", "INU핵심창의융합");

        GradeRecordResponseDto saved = save(record("0004323", "교양필수", null));

        assertEquals("INU핵심창의융합", saved.isuFldName());
        assertEquals("교양필수", saved.isuName());
    }

    @Test
    @DisplayName("빈 문자열 이수영역과 분반이 붙은 10자리 학수번호도 채운다")
    void blankFieldAndFullSubjectNumber_filled() {
        offering(spring, "0004323001", "교양필수", "INU핵심창의융합");

        assertEquals("INU핵심창의융합", save(record("0004323002", "교양필수", " ")).isuFldName());
    }

    @Test
    @DisplayName("같은 과목에 이수영역이 여러 개면 이수구분이 같은 것만 쓴다")
    void multipleFields_matchedByIsuName() {
        offering(spring, "XAA2047001", "기초과학", "기초과학");
        offering(spring, "XAA2047002", "교양선택", "과학과기술");

        assertEquals("과학과기술", save(record("XAA2047", "교양선택", null)).isuFldName());
    }

    @Test
    @DisplayName("이수구분이 없고 이수영역이 여러 개면 추정하지 않는다")
    void multipleFieldsWithoutIsuName_notGuessed() {
        offering(spring, "XAA2047001", "기초과학", "기초과학");
        offering(spring, "XAA2047002", "교양선택", "과학과기술");

        assertNull(save(record("XAA2047", null, null)).isuFldName());
    }

    @Test
    @DisplayName("이수구분이 개설강의와 다르면 채우지 않는다")
    void differentIsuName_notFilled() {
        offering(spring, "0004323001", "교양필수", "INU핵심창의융합");

        assertNull(save(record("0004323", "교양선택", null)).isuFldName());
    }

    @Test
    @DisplayName("다른 학기 개설강의는 쓰지 않는다")
    void otherSemester_notUsed() {
        offering(fall, "0004323001", "교양필수", "INU핵심창의융합");

        assertNull(save(record("0004323", "교양필수", null)).isuFldName());
    }

    @Test
    @DisplayName("개설강의의 이수영역도 비어 있으면 null로 둔다")
    void offeringWithoutField_notFilled() {
        offering(spring, "0004323001", "교양필수", null);

        assertNull(save(record("0004323", "교양필수", "")).isuFldName());
    }

    @Test
    @DisplayName("웹이 넣은 묶음 이름 INU핵심교양은 찾았을 때만 실제 이수영역으로 바꾼다")
    void placeholder_replacedOnlyWhenFound() {
        offering(spring, "0009073001", "교양필수", "INU핵심문제해결");

        assertEquals("INU핵심문제해결", save(record("0009073", "교양필수", "INU핵심교양")).isuFldName());
        assertEquals("INU핵심교양", save(record("0009999", "교양필수", "INU핵심교양")).isuFldName());
    }

    @Test
    @DisplayName("이수영역이 이미 있거나 과목 코드가 없으면 개설강의를 조회하지 않는다")
    void noLookupNeeded_skipsQuery() {
        offering(spring, "0009316001", "교양필수", "INU핵심글로벌");

        assertEquals("기초교양", save(record("0009316", "교양필수", "기초교양")).isuFldName());
        assertNull(save(record(null, null, null)).isuFldName());

        verify(courseOfferingRepository, never()).findIsuFieldsBySemesterIdAndCourseCodes(any(), any());
    }

    @Test
    @DisplayName("채울 과목이 여러 개여도 개설강의는 한 번만 조회한다")
    void multipleRecords_singleQuery() {
        em.flush();
        gradeRecordService.replaceGradeRecord(new GradeRecordSaveRequestDto(2021, SemesterTerm.FIRST, List.of(
                record("0004323", "교양필수", null),
                record("0009073", "교양필수", null),
                record("0009316", "교양필수", "기초교양"))), memberId);

        verify(courseOfferingRepository)
                .findIsuFieldsBySemesterIdAndCourseCodes(spring.getId(), Set.of("0004323", "0009073"));
    }
}
