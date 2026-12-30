package kr.inuappcenterportal.inuportal.member;



import kr.inuappcenterportal.inuportal.domain.member.dto.LoginDto;
import kr.inuappcenterportal.inuportal.domain.member.dto.MemberResponseDto;
import kr.inuappcenterportal.inuportal.domain.member.dto.MemberUpdateNicknameDto;
import kr.inuappcenterportal.inuportal.domain.member.dto.TokenDto;
import kr.inuappcenterportal.inuportal.domain.member.enums.SignupSource;
import kr.inuappcenterportal.inuportal.domain.member.model.Member;
import kr.inuappcenterportal.inuportal.domain.member.repository.MemberRepository;
import kr.inuappcenterportal.inuportal.domain.member.service.MemberService;
import kr.inuappcenterportal.inuportal.domain.department.enums.Department;
import kr.inuappcenterportal.inuportal.global.config.TokenProvider;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyErrorCode;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyException;
import kr.inuappcenterportal.inuportal.domain.dailyBrief.service.DailyBriefService;
import kr.inuappcenterportal.inuportal.domain.member.repository.SchoolLoginRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
public class MemberServiceTest {

    @InjectMocks
    private MemberService memberService;

    @Mock
    private MemberRepository memberRepository;

    @Mock
    private TokenProvider tokenProvider;

    @Mock
    private SchoolLoginRepository schoolLoginRepository;

    @Mock
    private DailyBriefService dailyBriefService;


    @Test
    @DisplayName("로그인 성공 테스트")
    public void loginSuccessTest() throws NoSuchFieldException, IllegalAccessException {
        //given
        String studentId = "20241234";
        String password = "12345";
        Member member = createMember(studentId);
        LoginDto loginDto = LoginDto.builder().studentId(studentId).password(password).build();
        when(schoolLoginRepository.loginCheck(studentId,password)).thenReturn(true);
        when(schoolLoginRepository.resolveRoles(studentId)).thenReturn(Collections.singletonList("ROLE_USER"));
        when(memberRepository.findByStudentId(studentId)).thenReturn(Optional.ofNullable(member));
        when(tokenProvider.createToken(eq("1"),eq(member.getRoles()), any(LocalDateTime.class))).thenReturn("testAccessToken");
        when(tokenProvider.createRefreshToken(eq("1"), any(LocalDateTime.class))).thenReturn("testRefreshToken");
        when(tokenProvider.getAccessTokenExpiry(any(LocalDateTime.class)))
                .thenAnswer(invocation -> invocation.getArgument(0, LocalDateTime.class).plusDays(1));
        when(tokenProvider.getRefreshTokenExpiry(any(LocalDateTime.class)))
                .thenAnswer(invocation -> invocation.getArgument(0, LocalDateTime.class).plusMonths(6));

        //when
        TokenDto tokenDto = memberService.schoolLogin(loginDto);

        //then

        assertAll(
                ()->assertEquals(tokenDto.getAccessToken(),"testAccessToken"),
                ()->assertEquals(tokenDto.getAccessToken(),"testAccessToken"),
                ()->assertFalse(tokenDto.isNewMember())
        );

        verify(schoolLoginRepository,times(1)).loginCheck(studentId,password);
        verify(schoolLoginRepository,times(1)).resolveRoles(studentId);
        verify(memberRepository, times(1)).findByStudentId(studentId);
    }

    @Test
    @DisplayName("학교 로그인 시 기존 관리자 권한은 유지된다")
    public void schoolLoginPreservesExistingAdminRole() throws NoSuchFieldException, IllegalAccessException {
        String studentId = "20241234";
        String password = "12345";
        LoginDto loginDto = LoginDto.builder().studentId(studentId).password(password).build();
        Member member = createMember(studentId);
        ReflectionTestUtils.setField(member, "roles", Collections.singletonList("ROLE_ADMIN"));

        when(schoolLoginRepository.loginCheck(studentId, password)).thenReturn(true);
        when(schoolLoginRepository.resolveRoles(studentId)).thenReturn(Collections.singletonList("ROLE_USER"));
        when(memberRepository.findByStudentId(studentId)).thenReturn(Optional.of(member));
        when(tokenProvider.createToken(eq("1"), eq(List.of("ROLE_ADMIN")), any(LocalDateTime.class))).thenReturn("testAccessToken");
        when(tokenProvider.createRefreshToken(eq("1"), any(LocalDateTime.class))).thenReturn("testRefreshToken");
        when(tokenProvider.getAccessTokenExpiry(any(LocalDateTime.class)))
                .thenAnswer(invocation -> invocation.getArgument(0, LocalDateTime.class).plusDays(1));
        when(tokenProvider.getRefreshTokenExpiry(any(LocalDateTime.class)))
                .thenAnswer(invocation -> invocation.getArgument(0, LocalDateTime.class).plusMonths(6));

        TokenDto tokenDto = memberService.schoolLogin(loginDto);

        assertEquals("testAccessToken", tokenDto.getAccessToken());
        assertEquals(List.of("ROLE_ADMIN"), member.getRoles());

        verify(memberRepository, never()).save(any(Member.class));
    }

    @Test
    @DisplayName("로그인 실패 테스트")
    public void loginFailTest(){
        //given
        String studentId = "20241234";
        String password = "12345";
        LoginDto loginDto = LoginDto.builder().studentId(studentId).password(password).build();
        when(schoolLoginRepository.loginCheck(studentId,password)).thenReturn(false);

        //when
        MyException exception = assertThrows(MyException.class,()->memberService.schoolLogin(loginDto));

        //then
        assertEquals(exception.getErrorCode().getMessage(),"학번 또는 비밀번호가 틀립니다.");
        verify(schoolLoginRepository,times(1)).loginCheck(studentId,password);
    }


    @Test
    @DisplayName("신규 회원 생성 테스트")
    public void createMemberTest(){
        //given
        String schoolNumber= "201900000";

        //when
        memberService.createMember(schoolNumber);

        //then
        verify(memberRepository).save(any());
        verify(dailyBriefService, times(1)).createDefaultSetting(any());
    }

    @Test
    @DisplayName("토큰 발급 테스트")
    public void createToken() throws NoSuchFieldException, IllegalAccessException {
        //given
        String studentId = "20241234";
        Member member = createMember(studentId);
        when(tokenProvider.createToken(eq("1"),eq(member.getRoles()), any(LocalDateTime.class))).thenReturn("testAccessToken");
        when(tokenProvider.createRefreshToken(eq("1"), any(LocalDateTime.class))).thenReturn("testRefreshToken");
        when(tokenProvider.getAccessTokenExpiry(any(LocalDateTime.class)))
                .thenAnswer(invocation -> invocation.getArgument(0, LocalDateTime.class).plusDays(1));
        when(tokenProvider.getRefreshTokenExpiry(any(LocalDateTime.class)))
                .thenAnswer(invocation -> invocation.getArgument(0, LocalDateTime.class).plusMonths(6));

        //when
        TokenDto tokenDto = memberService.login(member);

        //then
        assertAll(
                ()->assertEquals(tokenDto.getAccessToken(),"testAccessToken"),
                ()->assertEquals(tokenDto.getAccessToken(),"testAccessToken")
        );

        verify(tokenProvider, times(1)).createToken(eq("1"), eq(member.getRoles()), any(LocalDateTime.class));
        verify(tokenProvider, times(1)).createRefreshToken(eq("1"), any(LocalDateTime.class));
    }
    private Member createMember(String studentId) throws NoSuchFieldException, IllegalAccessException {
        Member member = Member.builder().studentId(studentId).roles(Collections.singletonList("ROLE_USER")).build();
        ReflectionTestUtils.setField(member,"id",1L);
        ReflectionTestUtils.setField(member,"intipJoinedAt", LocalDateTime.of(2025, 3, 2, 10, 0));
        return member;
    }

    @Test
    @DisplayName("토큰 재발급 성공 테스트")
    public void refreshTokenTest() throws NoSuchFieldException, IllegalAccessException {
        //given
        String token = "testToken";
        when(tokenProvider.validateRefreshToken(token)).thenReturn(true);
        when(tokenProvider.getUsernameByRefresh(token)).thenReturn("1");
        String studentId = "20241234";
        Member member = createMember(studentId);
        when(tokenProvider.createToken(eq("1"),eq(member.getRoles()), any(LocalDateTime.class))).thenReturn("testAccessToken");
        when(tokenProvider.createRefreshToken(eq("1"), any(LocalDateTime.class))).thenReturn("testRefreshToken");
        when(tokenProvider.getAccessTokenExpiry(any(LocalDateTime.class)))
                .thenAnswer(invocation -> invocation.getArgument(0, LocalDateTime.class).plusDays(1));
        when(tokenProvider.getRefreshTokenExpiry(any(LocalDateTime.class)))
                .thenAnswer(invocation -> invocation.getArgument(0, LocalDateTime.class).plusMonths(6));
        when(memberRepository.findById(1L)).thenReturn(Optional.of(member));

        //when
        TokenDto tokenDto = memberService.refreshToken(token);

        //then
        assertAll(
                ()->assertEquals(tokenDto.getAccessToken(),"testAccessToken"),
                ()->assertEquals(tokenDto.getAccessToken(),"testAccessToken")
        );

        verify(memberRepository, times(1)).findById(1L);
        verify(tokenProvider, times(1)).validateRefreshToken(token);
        verify(tokenProvider, times(1)).getUsernameByRefresh(token);
    }

    @Test
    @DisplayName("토큰 재발급 실패 테스트")
    public void refreshFailTest(){
        //given
        String token = "testToken";
        when(tokenProvider.validateRefreshToken(token)).thenReturn(false);

        //when
        MyException exception = assertThrows(MyException.class, ()->memberService.refreshToken(token));

        //then
        assertEquals(exception.getErrorCode().getMessage(),"만료된 토큰입니다.");
    }

    @Test
    @DisplayName("회원 정보 수정 성공 테스트")
    public void updateMemberSuccessTest() throws NoSuchFieldException, IllegalAccessException {
        //given
        long id = 1L;
        String nickname = "newNickname";
        Long fire = 3L;
        MemberUpdateNicknameDto dto = MemberUpdateNicknameDto.builder().nickname(nickname).fireId(fire).build();
        Member member = createMember("20241234");
        when(memberRepository.findById(id)).thenReturn(Optional.of(member));
        when(memberRepository.existsByNickname(nickname)).thenReturn(false);

        //when
        Long memberId = memberService.updateMemberNicknameFireId(id,dto);

        //then
        assertEquals(memberId,id);
        verify(memberRepository, times(1)).findById(id);
        verify(memberRepository, times(1)).findById(id);
    }

    @Test
    @DisplayName("회원 정보 수정 실패 테스트 - 중복 닉네임")
    public void updateMemberFailDuplicatedNicknameTest() throws NoSuchFieldException, IllegalAccessException {
        //given
        long id = 1L;
        String nickname = "newNickname";
        Long fire = 3L;
        MemberUpdateNicknameDto dto = MemberUpdateNicknameDto.builder().nickname(nickname).fireId(fire).build();
        Member member = createMember("20241234");
        when(memberRepository.findById(id)).thenReturn(Optional.of(member));
        when(memberRepository.existsByNickname(nickname)).thenReturn(true);

        //when
        MyException exception = assertThrows(MyException.class, ()->memberService.updateMemberNicknameFireId(id,dto));

        //then
        assertEquals(exception.getErrorCode().getMessage(),"동일한 닉네임이 존재합니다.");
        verify(memberRepository, times(1)).findById(id);
        verify(memberRepository, times(1)).findById(id);
    }

    @Test
    @DisplayName("회원 정보 수정 실패 테스트 - 공백 닉네임")
    public void updateMemberFailBlankNicknameTest() throws NoSuchFieldException, IllegalAccessException {
        //given
        long id = 1L;
        String nickname = "      ";
        Long fire = 3L;
        MemberUpdateNicknameDto dto = MemberUpdateNicknameDto.builder().nickname(nickname).fireId(fire).build();
        Member member = createMember("20241234");
        when(memberRepository.findById(id)).thenReturn(Optional.of(member));
        when(memberRepository.existsByNickname(nickname)).thenReturn(false);

        //when
        MyException exception = assertThrows(MyException.class, ()->memberService.updateMemberNicknameFireId(id,dto));

        //then
        assertEquals(exception.getErrorCode().getMessage(),"닉네임이 빈칸 혹은 공백입니다.");
        verify(memberRepository, times(1)).findById(id);
        verify(memberRepository, times(1)).findById(id);
    }

    @Test
    @DisplayName("회원 정보 수정 실패 테스트 - 금지 키워드 닉네임")
    public void updateMemberFailForbiddenNicknameKeywordTest() throws NoSuchFieldException, IllegalAccessException {
        //given
        long id = 1L;
        String nickname = "인팁도우미";
        Long fire = 3L;
        MemberUpdateNicknameDto dto = MemberUpdateNicknameDto.builder().nickname(nickname).fireId(fire).build();
        Member member = createMember("20241234");
        when(memberRepository.findById(id)).thenReturn(Optional.of(member));

        //when
        MyException exception = assertThrows(MyException.class, ()->memberService.updateMemberNicknameFireId(id,dto));

        //then
        assertEquals(exception.getErrorCode().getMessage(),"사용할 수 없는 단어(알림, 운영진 등)가 포함된 닉네임입니다.");
        verify(memberRepository, times(1)).findById(id);
    }

    @Test
    @DisplayName("회원 정보 수정 실패 테스트 - 금지 키워드 대소문자/공백 우회")
    public void updateMemberFailForbiddenNicknameKeywordWithWhitespaceAndCaseTest() throws NoSuchFieldException, IllegalAccessException {
        //given
        long id = 1L;
        String nickname = "운  영  자";
        Long fire = 3L;
        MemberUpdateNicknameDto dto = MemberUpdateNicknameDto.builder().nickname(nickname).fireId(fire).build();
        Member member = createMember("20241234");
        when(memberRepository.findById(id)).thenReturn(Optional.of(member));

        //when
        MyException exception = assertThrows(MyException.class, ()->memberService.updateMemberNicknameFireId(id,dto));

        //then
        assertEquals(exception.getErrorCode().getMessage(),"사용할 수 없는 단어(알림, 운영진 등)가 포함된 닉네임입니다.");
        verify(memberRepository, times(1)).findById(id);
    }

    @Test
    @DisplayName("회원 정보 수정 실패 테스트 - 공백 요청")
    public void updateMemberFailNullTest() throws NoSuchFieldException, IllegalAccessException {
        //given
        long id = 1L;
        MemberUpdateNicknameDto dto = MemberUpdateNicknameDto.builder().build();
        Member member = createMember("20241234");
        when(memberRepository.findById(id)).thenReturn(Optional.of(member));

        //when
        MyException exception = assertThrows(MyException.class, ()->memberService.updateMemberNicknameFireId(id,dto));

        //then
        assertEquals(exception.getErrorCode().getMessage(),"닉네임, 횃불이 아이디 모두 공백입니다.");
        verify(memberRepository, times(1)).findById(id);
        verify(memberRepository, times(1)).findById(id);
    }

    @Test
    @DisplayName("탈퇴한 회원은 refresh 토큰으로 재발급받을 수 없다")
    public void refreshTokenWithdrawnMemberTest() throws NoSuchFieldException, IllegalAccessException {
        //given
        String token = "testToken";
        when(tokenProvider.validateRefreshToken(token)).thenReturn(true);
        when(tokenProvider.getUsernameByRefresh(token)).thenReturn("1");
        Member member = createMember("20241234");
        member.withdraw(LocalDateTime.now());
        when(memberRepository.findById(1L)).thenReturn(Optional.of(member));

        //when
        MyException exception = assertThrows(MyException.class, () -> memberService.refreshToken(token));

        //then
        assertEquals(MyErrorCode.WITHDRAWN_MEMBER, exception.getErrorCode());
        verify(tokenProvider, never()).createToken(any(), any(), any());
    }

    @Test
    @DisplayName("탈퇴 회원 표시 이름('탈퇴한 사용자')은 닉네임으로 쓸 수 없다")
    public void withdrawnNicknameForbiddenTest() throws NoSuchFieldException, IllegalAccessException {
        //given
        Member member = createMember("20241234");
        when(memberRepository.findById(1L)).thenReturn(Optional.of(member));
        MemberUpdateNicknameDto dto = MemberUpdateNicknameDto.builder().nickname("탈퇴한 사용자").build();

        //when
        MyException exception = assertThrows(MyException.class, () -> memberService.updateMemberNicknameFireId(1L, dto));

        //then
        assertEquals(MyErrorCode.INVALID_NICKNAME_KEYWORD, exception.getErrorCode());
    }

    @Test
    @DisplayName("회원 정보 가져오기 테스트 - 일반회원")
    public void getMemberUserTest() throws NoSuchFieldException, IllegalAccessException {
        //given
        Long fire = 3L;
        String studentId = "20231234";
        Member member = createMember(studentId);
        member.updateFire(fire);

        //when
        MemberResponseDto memberResponseDto = memberService.getMember(member);

        //given
        assertAll(
                ()->assertEquals(memberResponseDto.getFireId(),fire),
                ()->assertEquals(memberResponseDto.getId(),1L),
                ()->assertEquals(memberResponseDto.getNickname(),studentId),
                ()->assertEquals(memberResponseDto.getRole(),"user")
        );
    }

    @Test
    @DisplayName("회원 정보 가져오기 테스트 - 관리자")
    public void getMemberAdminTest() throws NoSuchFieldException, IllegalAccessException {
        //given
        Long fire = 3L;
        String studentId = "20231234";
        Member member = createMember(studentId);
        ReflectionTestUtils.setField(member,"roles",Collections.singletonList("ROLE_ADMIN"));
        member.updateFire(fire);

        //when
        MemberResponseDto memberResponseDto = memberService.getMember(member);

        //given
        assertAll(
                ()->assertEquals(memberResponseDto.getFireId(),fire),
                ()->assertEquals(memberResponseDto.getId(),1L),
                ()->assertEquals(memberResponseDto.getNickname(),studentId),
                ()->assertEquals(memberResponseDto.getRole(),"admin")
        );
    }

    @Test
    @DisplayName("회원 학과 변경 테스트")
    public void updateMemberDepartmentTest() {
        Member member = Member.builder().studentId("202301452").roles(Collections.singletonList("ROLE_USER")).build();

        member.updateDepartment(Department.COMPUTER_ENGINEERING);

        assertEquals(Department.COMPUTER_ENGINEERING, member.getDepartment());
    }

    @Test
    @DisplayName("회원 약관 동의 테스트")
    public void agreeTermsTest() {
        Member member = Member.builder().studentId("202301452").roles(Collections.singletonList("ROLE_USER")).build();

        assertFalse(member.getTermsAgreed());

        member.agreeTerms();

        assertTrue(member.getTermsAgreed());
    }

    @Test
    @DisplayName("주변 친구 노출 설정 변경 테스트")
    public void updateNearbyVisibilityTest() {
        Member member = Member.builder().studentId("202301452").roles(Collections.singletonList("ROLE_USER")).build();
        ReflectionTestUtils.setField(member, "id", 1L);
        when(memberRepository.findById(1L)).thenReturn(Optional.of(member));

        assertFalse(member.getNearbyVisibility());

        memberService.updateNearbyVisibility(1L, true);
        assertTrue(member.getNearbyVisibility());

        memberService.updateNearbyVisibility(1L, false);
        assertFalse(member.getNearbyVisibility());
    }

    @Test
    @DisplayName("위치 정보 갱신 성공 테스트")
    public void updateLocationSuccessTest() {
        Member member = Member.builder().studentId("202301452").roles(Collections.singletonList("ROLE_USER")).build();
        ReflectionTestUtils.setField(member, "id", 1L);
        when(memberRepository.findById(1L)).thenReturn(Optional.of(member));

        kr.inuappcenterportal.inuportal.domain.member.dto.LocationUpdateRequestDto dto =
                new kr.inuappcenterportal.inuportal.domain.member.dto.LocationUpdateRequestDto(37.4638, 126.6321);

        memberService.updateLocation(1L, dto);

        assertEquals(37.4638, member.getLatitude());
        assertEquals(126.6321, member.getLongitude());
        assertNotNull(member.getLocationUpdatedAt());
    }

    @Test
    @DisplayName("위치 정보 갱신 실패 - 파라미터 누락")
    public void updateLocationMissingParameterTest() {
        kr.inuappcenterportal.inuportal.domain.member.dto.LocationUpdateRequestDto dto =
                new kr.inuappcenterportal.inuportal.domain.member.dto.LocationUpdateRequestDto(null, 126.6321);

        MyException ex = assertThrows(MyException.class, () -> memberService.updateLocation(1L, dto));
        assertEquals(kr.inuappcenterportal.inuportal.global.exception.ex.MyErrorCode.REQUIRED_LOCATION_PARAMETER, ex.getErrorCode());
    }

    @Test
    @DisplayName("위치 정보 갱신 실패 - 위경도 범위 오류")
    public void updateLocationInvalidRangeTest() {
        kr.inuappcenterportal.inuportal.domain.member.dto.LocationUpdateRequestDto dto =
                new kr.inuappcenterportal.inuportal.domain.member.dto.LocationUpdateRequestDto(95.0, 126.6321);

        MyException ex = assertThrows(MyException.class, () -> memberService.updateLocation(1L, dto));
        assertEquals(kr.inuappcenterportal.inuportal.global.exception.ex.MyErrorCode.INVALID_LOCATION_VALUE, ex.getErrorCode());
    }

    @Test
    @DisplayName("수강신청 출처 최초 로그인 시 SUGANG 및 intipJoinedAt=null 로 생성되고 DailyBriefSetting 은 만들지 않는다")
    public void sugangLoginCreatesUnjoinedMemberWithoutDailyBrief() {
        String studentId = "202612345";
        LoginDto loginDto = LoginDto.builder().studentId(studentId).password("pw").build();
        when(memberRepository.findByStudentId(studentId)).thenReturn(Optional.empty());
        when(schoolLoginRepository.loginCheck(studentId, "pw")).thenReturn(true);
        when(schoolLoginRepository.resolveRoles(studentId)).thenReturn(List.of("ROLE_USER"));
        when(memberRepository.save(any(Member.class))).thenAnswer(inv -> {
            Member m = inv.getArgument(0);
            ReflectionTestUtils.setField(m, "id", 10L);
            return m;
        });
        when(tokenProvider.createToken(eq("10"), any(), any())).thenReturn("access");
        when(tokenProvider.createRefreshToken(eq("10"), any())).thenReturn("refresh");
        when(tokenProvider.getAccessTokenExpiry(any())).thenAnswer(inv -> inv.getArgument(0, LocalDateTime.class).plusDays(1));
        when(tokenProvider.getRefreshTokenExpiry(any())).thenAnswer(inv -> inv.getArgument(0, LocalDateTime.class).plusMonths(6));

        TokenDto token = memberService.schoolLogin(loginDto, SignupSource.SUGANG);

        assertTrue(token.isNewMember());
        verify(dailyBriefService, never()).createDefaultSetting(any());
        verify(memberRepository).save(argThat(m ->
                m.getSignupSource() == SignupSource.SUGANG
                        && m.getIntipJoinedAt() == null
                        && !m.isIntipMember()
        ));
    }

    @Test
    @DisplayName("기 가입 intip 회원이 수강신청 출처로 로그인해도 기존 signupSource, intipJoinedAt, roles 가 유지된다")
    public void existingIntipMemberSugangLoginPreservesState() throws Exception {
        String studentId = "20241234";
        LocalDateTime originalJoinedAt = LocalDateTime.of(2025, 3, 2, 10, 0);
        Member member = createMember(studentId);
        member.setSignupSource(SignupSource.INTIP);
        member.markIntipJoined(originalJoinedAt);
        ReflectionTestUtils.setField(member, "roles", List.of("ROLE_ADMIN"));
        LoginDto loginDto = LoginDto.builder().studentId(studentId).password("pw").build();

        when(memberRepository.findByStudentId(studentId)).thenReturn(Optional.of(member));
        when(schoolLoginRepository.loginCheck(studentId, "pw")).thenReturn(true);
        when(schoolLoginRepository.resolveRoles(studentId)).thenReturn(List.of("ROLE_USER"));
        when(tokenProvider.createToken(eq("1"), eq(List.of("ROLE_ADMIN")), any())).thenReturn("access");
        when(tokenProvider.createRefreshToken(eq("1"), any())).thenReturn("refresh");
        when(tokenProvider.getAccessTokenExpiry(any())).thenAnswer(inv -> inv.getArgument(0, LocalDateTime.class).plusDays(1));
        when(tokenProvider.getRefreshTokenExpiry(any())).thenAnswer(inv -> inv.getArgument(0, LocalDateTime.class).plusMonths(6));

        TokenDto token = memberService.schoolLogin(loginDto, SignupSource.SUGANG);

        assertFalse(token.isNewMember());
        assertEquals(SignupSource.INTIP, member.getSignupSource());
        assertEquals(originalJoinedAt, member.getIntipJoinedAt());
        assertEquals(List.of("ROLE_ADMIN"), member.getRoles());
        verify(memberRepository, never()).save(any());
    }

    @Test
    @DisplayName("수강신청 전용 계정이 intip 출처로 로그인하면 isNewMember=true 를 반환한다")
    public void sugangOnlyMemberIntipLoginReturnsNewMemberTrue() throws Exception {
        String studentId = "202612345";
        Member member = createMember(studentId);
        member.setSignupSource(SignupSource.SUGANG);
        ReflectionTestUtils.setField(member, "intipJoinedAt", null);
        LoginDto loginDto = LoginDto.builder().studentId(studentId).password("pw").build();

        when(memberRepository.findByStudentId(studentId)).thenReturn(Optional.of(member));
        when(schoolLoginRepository.loginCheck(studentId, "pw")).thenReturn(true);
        when(schoolLoginRepository.resolveRoles(studentId)).thenReturn(List.of("ROLE_USER"));
        when(tokenProvider.createToken(eq("1"), any(), any())).thenReturn("access");
        when(tokenProvider.createRefreshToken(eq("1"), any())).thenReturn("refresh");
        when(tokenProvider.getAccessTokenExpiry(any())).thenAnswer(inv -> inv.getArgument(0, LocalDateTime.class).plusDays(1));
        when(tokenProvider.getRefreshTokenExpiry(any())).thenAnswer(inv -> inv.getArgument(0, LocalDateTime.class).plusMonths(6));

        TokenDto token = memberService.schoolLogin(loginDto, SignupSource.INTIP);

        assertTrue(token.isNewMember());
        assertNull(member.getIntipJoinedAt());
    }

    @Test
    @DisplayName("수강신청 전용 계정이 약관 동의 또는 닉네임 변경 시 정식 회원으로 전환되고 DailyBriefSetting 이 생성된다")
    public void sugangOnlyMemberTransitionsOnAgreeTermsAndNicknameChange() throws Exception {
        Member memberForTerms = createMember("202600001");
        memberForTerms.setSignupSource(SignupSource.SUGANG);
        ReflectionTestUtils.setField(memberForTerms, "intipJoinedAt", null);
        when(memberRepository.findById(1L)).thenReturn(Optional.of(memberForTerms));

        memberService.agreeTerms(1L);

        assertTrue(memberForTerms.isIntipMember());
        assertNotNull(memberForTerms.getIntipJoinedAt());
        verify(dailyBriefService, times(1)).createDefaultSetting(memberForTerms);

        Member memberForNick = createMember("202600002");
        ReflectionTestUtils.setField(memberForNick, "id", 2L);
        memberForNick.setSignupSource(SignupSource.SUGANG);
        ReflectionTestUtils.setField(memberForNick, "intipJoinedAt", null);
        when(memberRepository.findById(2L)).thenReturn(Optional.of(memberForNick));
        when(memberRepository.existsByNickname("새닉네임")).thenReturn(false);

        memberService.updateMemberNicknameFireId(2L, MemberUpdateNicknameDto.builder().nickname("새닉네임").build());

        assertTrue(memberForNick.isIntipMember());
        assertNotNull(memberForNick.getIntipJoinedAt());
        verify(dailyBriefService, times(1)).createDefaultSetting(memberForNick);
    }
}
