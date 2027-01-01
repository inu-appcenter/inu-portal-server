package kr.inuappcenterportal.inuportal.member;

import kr.inuappcenterportal.inuportal.domain.firebase.service.FcmAsyncService;
import kr.inuappcenterportal.inuportal.domain.member.dto.FriendInviteCodeResponseDto;
import kr.inuappcenterportal.inuportal.domain.member.model.FriendInviteCode;
import kr.inuappcenterportal.inuportal.domain.member.model.Member;
import kr.inuappcenterportal.inuportal.domain.member.repository.BlockRepository;
import kr.inuappcenterportal.inuportal.domain.member.repository.FriendInviteCodeRepository;
import kr.inuappcenterportal.inuportal.domain.member.repository.FriendRepository;
import kr.inuappcenterportal.inuportal.domain.member.repository.MemberRepository;
import kr.inuappcenterportal.inuportal.domain.member.service.FriendInviteService;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyErrorCode;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FriendInviteServiceTest {

    @Mock
    private FriendInviteCodeRepository friendInviteCodeRepository;
    @Mock
    private FriendRepository friendRepository;
    @Mock
    private MemberRepository memberRepository;
    @Mock
    private BlockRepository blockRepository;
    @Mock
    private FcmAsyncService fcmAsyncService;

    private Clock fixedClock;
    private FriendInviteService friendInviteService;

    @BeforeEach
    void setUp() {
        fixedClock = Clock.fixed(Instant.parse("2027-01-01T14:00:00Z"), ZoneId.of("Asia/Seoul"));
        friendInviteService = new FriendInviteService(
                friendInviteCodeRepository,
                friendRepository,
                memberRepository,
                blockRepository,
                fcmAsyncService,
                fixedClock
        );
        ReflectionTestUtils.setField(friendInviteService, "friendInviteBaseUrl", "https://intip.inuappcenter.kr");
    }

    private Member member(long id, String studentId) {
        Member m = Member.builder().studentId(studentId).roles(List.of("ROLE_USER")).build();
        ReflectionTestUtils.setField(m, "id", id);
        return m;
    }

    @Test
    @DisplayName("신규 초대 코드 발급 시 expiresAt이 현재 시각 + 7일로 설정된다")
    void getOrCreateInviteCode_issuesWith7DaysExpiry() {
        Member owner = member(1L, "202400001");
        LocalDateTime now = LocalDateTime.now(fixedClock);

        when(memberRepository.findById(1L)).thenReturn(Optional.of(owner));
        when(friendInviteCodeRepository.findFirstByMemberAndRevokedAtIsNullOrderByIdDesc(owner))
                .thenReturn(Optional.empty());
        when(friendInviteCodeRepository.existsByCode(anyString())).thenReturn(false);
        when(friendInviteCodeRepository.save(any(FriendInviteCode.class))).thenAnswer(inv -> inv.getArgument(0));

        FriendInviteCodeResponseDto res = friendInviteService.getOrCreateInviteCode(1L);

        assertThat(res.code()).hasSize(22);
        assertThat(res.expiresAt()).isEqualTo(now.plusDays(7));
    }

    @Test
    @DisplayName("기존 활성 코드가 만료됐으면 자동으로 폐기하고 새 7일 코드를 발급한다")
    void getOrCreateInviteCode_reissuesWhenExpired() {
        Member owner = member(1L, "202400001");
        LocalDateTime now = LocalDateTime.now(fixedClock);
        FriendInviteCode expired = FriendInviteCode.builder()
                .member(owner)
                .code("expiredCode12345678901")
                .expiresAt(now.minusMinutes(1))
                .build();

        when(memberRepository.findById(1L)).thenReturn(Optional.of(owner));
        when(friendInviteCodeRepository.findFirstByMemberAndRevokedAtIsNullOrderByIdDesc(owner))
                .thenReturn(Optional.of(expired));
        when(friendInviteCodeRepository.existsByCode(anyString())).thenReturn(false);
        when(friendInviteCodeRepository.save(any(FriendInviteCode.class))).thenAnswer(inv -> inv.getArgument(0));

        FriendInviteCodeResponseDto res = friendInviteService.getOrCreateInviteCode(1L);

        assertThat(expired.isRevoked()).isTrue();
        assertThat(res.code()).isNotEqualTo("expiredCode12345678901");
        assertThat(res.expiresAt()).isEqualTo(now.plusDays(7));
    }

    @Test
    @DisplayName("만료된 초대 코드로 미리보기나 수락 요청 시 NOT_FOUND_FRIEND_INVITE_CODE가 발생한다")
    void expiredInviteCode_rejectedOnPreviewAndAccept() {
        Member owner = member(1L, "202400001");
        Member accepter = member(2L, "202400002");
        LocalDateTime now = LocalDateTime.now(fixedClock);
        FriendInviteCode expired = FriendInviteCode.builder()
                .member(owner)
                .code("expiredCode12345678901")
                .expiresAt(now)
                .build();

        when(friendInviteCodeRepository.findByCodeAndRevokedAtIsNull("expiredCode12345678901"))
                .thenReturn(Optional.of(expired));
        when(memberRepository.findById(2L)).thenReturn(Optional.of(accepter));

        assertThatThrownBy(() -> friendInviteService.getInvitePreview("expiredCode12345678901"))
                .isInstanceOf(MyException.class)
                .extracting(e -> ((MyException) e).getErrorCode())
                .isEqualTo(MyErrorCode.NOT_FOUND_FRIEND_INVITE_CODE);

        assertThatThrownBy(() -> friendInviteService.acceptInvite(2L, "expiredCode12345678901"))
                .isInstanceOf(MyException.class)
                .extracting(e -> ((MyException) e).getErrorCode())
                .isEqualTo(MyErrorCode.NOT_FOUND_FRIEND_INVITE_CODE);
    }
}
