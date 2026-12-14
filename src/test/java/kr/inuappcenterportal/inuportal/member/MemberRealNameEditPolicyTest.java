package kr.inuappcenterportal.inuportal.member;

import kr.inuappcenterportal.inuportal.domain.member.dto.MemberResponseDto;
import kr.inuappcenterportal.inuportal.domain.member.dto.MemberUpdateNicknameDto;
import kr.inuappcenterportal.inuportal.domain.member.enums.RealNameSource;
import kr.inuappcenterportal.inuportal.domain.member.model.Member;
import kr.inuappcenterportal.inuportal.domain.member.repository.MemberNameConsentRepository;
import kr.inuappcenterportal.inuportal.domain.member.repository.MemberRepository;
import kr.inuappcenterportal.inuportal.domain.member.service.MemberService;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyErrorCode;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MemberRealNameEditPolicyTest {

    @InjectMocks
    private MemberService memberService;

    @Mock
    private MemberRepository memberRepository;

    @Mock
    private MemberNameConsentRepository memberNameConsentRepository;

    private Member createMember(Long id, String studentId) {
        Member member = Member.builder()
                .studentId(studentId)
                .roles(List.of("ROLE_USER"))
                .build();
        ReflectionTestUtils.setField(member, "id", id);
        return member;
    }

    private MemberUpdateNicknameDto createRealNameDto(String realName, RealNameSource source) {
        MemberUpdateNicknameDto dto = new MemberUpdateNicknameDto();
        ReflectionTestUtils.setField(dto, "realName", realName);
        ReflectionTestUtils.setField(dto, "realNameSource", source);
        return dto;
    }

    @Test
    @DisplayName("최초 수동 실명 등록은 수정 횟수를 소모하지 않고 1회 수정 가능 상태를 유지한다")
    void initialManualRegistrationKeepsOneEditChance() {
        Member member = createMember(1L, "202501001");
        when(memberRepository.findById(1L)).thenReturn(Optional.of(member));

        memberService.updateMemberNicknameFireId(1L, createRealNameDto("홍길동", RealNameSource.MANUAL));

        assertEquals("홍길동", member.getRealName());
        assertEquals(0, member.getRealNameEditCountValue());
        assertTrue(member.canEditRealName());

        MemberResponseDto res = MemberResponseDto.userMember(member);
        assertEquals(0, res.getRealNameEditCount());
        assertTrue(res.isCanEditRealName());
    }

    @Test
    @DisplayName("수동 실명은 1회까지 수정할 수 있고 2회차 수정 시 REAL_NAME_EDIT_LIMIT_EXCEEDED 예외가 발생한다")
    void manualRealNameAllowsOnlyOneEdit() {
        Member member = createMember(2L, "202501002");
        member.updateRealName("홍길동", RealNameSource.MANUAL);
        when(memberRepository.findById(2L)).thenReturn(Optional.of(member));

        // 1회차 수정 성공
        memberService.updateMemberNicknameFireId(2L, createRealNameDto("김철수", RealNameSource.MANUAL));
        assertEquals("김철수", member.getRealName());
        assertEquals(1, member.getRealNameEditCountValue());
        assertFalse(member.canEditRealName());

        // 2회차 수정 차단
        MyException ex = assertThrows(
                MyException.class,
                () -> memberService.updateMemberNicknameFireId(2L, createRealNameDto("이영희", RealNameSource.MANUAL))
        );
        assertEquals(MyErrorCode.REAL_NAME_EDIT_LIMIT_EXCEEDED, ex.getErrorCode());
        assertEquals("김철수", member.getRealName());
    }

    @Test
    @DisplayName("동일한 실명으로 요청하면 수정 횟수를 소모하지 않는다")
    void sameRealNameIsNoOp() {
        Member member = createMember(3L, "202501003");
        member.updateRealName("홍길동", RealNameSource.MANUAL);
        when(memberRepository.findById(3L)).thenReturn(Optional.of(member));

        memberService.updateMemberNicknameFireId(3L, createRealNameDto("홍길동", RealNameSource.MANUAL));

        assertEquals(0, member.getRealNameEditCountValue());
        assertTrue(member.canEditRealName());
    }

    @Test
    @DisplayName("포털로 인증된 실명은 수정할 수 없다")
    void portalVerifiedRealNameCannotBeEdited() {
        Member member = createMember(4L, "202501004");
        member.updateRealName("홍길동", RealNameSource.PORTAL_SCRAPE);
        member.setIsAcademicVerified(true);
        when(memberRepository.findById(4L)).thenReturn(Optional.of(member));

        assertFalse(member.canEditRealName());
        MyException ex = assertThrows(
                MyException.class,
                () -> memberService.updateMemberNicknameFireId(4L, createRealNameDto("김철수", RealNameSource.MANUAL))
        );
        assertEquals(MyErrorCode.REAL_NAME_VERIFIED_LOCKED, ex.getErrorCode());
    }
}
