package kr.inuappcenterportal.inuportal.member;

import kr.inuappcenterportal.inuportal.domain.firebase.enums.FcmMessageType;
import kr.inuappcenterportal.inuportal.domain.firebase.service.FcmAsyncService;
import kr.inuappcenterportal.inuportal.domain.member.dto.FriendRequestDto;
import kr.inuappcenterportal.inuportal.domain.member.enums.FriendStatus;
import kr.inuappcenterportal.inuportal.domain.member.model.Friend;
import kr.inuappcenterportal.inuportal.domain.member.model.Member;
import kr.inuappcenterportal.inuportal.domain.member.repository.BlockRepository;
import kr.inuappcenterportal.inuportal.domain.member.repository.FriendRepository;
import kr.inuappcenterportal.inuportal.domain.member.repository.MemberRepository;
import kr.inuappcenterportal.inuportal.domain.member.service.FriendService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FriendServiceTest {

    @Mock
    private FriendRepository friendRepository;

    @Mock
    private MemberRepository memberRepository;

    @Mock
    private BlockRepository blockRepository;

    @Mock
    private FcmAsyncService fcmAsyncService;

    @InjectMocks
    private FriendService friendService;

    @Test
    @DisplayName("친구 요청 시 FCM 알림에 correct path (/chat/list?category=친구)가 전달되어야 한다")
    void requestFriend_sendsFcmNotificationWithCorrectPath() {
        Member requester = Member.builder().studentId("202000001").roles(List.of("ROLE_USER")).build();
        requester.updateNicknameAndFire("requester", 1L);
        ReflectionTestUtils.setField(requester, "id", 1L);

        Member receiver = Member.builder().studentId("202000002").roles(List.of("ROLE_USER")).build();
        receiver.updateNicknameAndFire("receiver", 2L);
        ReflectionTestUtils.setField(receiver, "id", 2L);

        FriendRequestDto dto = new FriendRequestDto();
        ReflectionTestUtils.setField(dto, "nickname", "receiver");

        when(memberRepository.findById(1L)).thenReturn(Optional.of(requester));
        when(memberRepository.findByNicknameAndDeletedAtIsNull("receiver")).thenReturn(Optional.of(receiver));
        when(friendRepository.existsByRequesterAndReceiver(requester, receiver)).thenReturn(false);
        when(friendRepository.existsByRequesterAndReceiver(receiver, requester)).thenReturn(false);
        when(blockRepository.existsByBlockerAndBlocked(requester, receiver)).thenReturn(false);
        when(blockRepository.existsByBlockerAndBlocked(receiver, requester)).thenReturn(false);
        when(friendRepository.save(any(Friend.class))).thenAnswer(invocation -> {
            Friend f = invocation.getArgument(0);
            ReflectionTestUtils.setField(f, "id", 100L);
            return f;
        });

        friendService.requestFriend(1L, dto);

        verify(fcmAsyncService).sendAsyncTrackedNotification(
                eq(List.of(2L)),
                eq("requester님이 친구 요청을 보냈어요."),
                eq("수락하고 서로의 시간표를 확인해보세요!"),
                eq(FcmMessageType.FRIEND),
                eq(100L),
                eq("/chat/list?category=친구")
        );
    }

    @Test
    @DisplayName("친구 수락 시 FCM 알림에 correct path (/chat/list?category=친구)가 전달되어야 한다")
    void acceptFriend_sendsFcmNotificationWithCorrectPath() {
        Member requester = Member.builder().studentId("202000001").roles(List.of("ROLE_USER")).build();
        requester.updateNicknameAndFire("requester", 1L);
        ReflectionTestUtils.setField(requester, "id", 1L);

        Member receiver = Member.builder().studentId("202000002").roles(List.of("ROLE_USER")).build();
        receiver.updateNicknameAndFire("receiver", 2L);
        ReflectionTestUtils.setField(receiver, "id", 2L);

        Friend friend = Friend.builder().requester(requester).receiver(receiver).status(FriendStatus.PENDING).build();
        ReflectionTestUtils.setField(friend, "id", 100L);

        when(friendRepository.findById(100L)).thenReturn(Optional.of(friend));
        when(friendRepository.updateStatusIfMatches(eq(100L), eq(FriendStatus.PENDING), eq(FriendStatus.ACCEPTED), any()))
                .thenReturn(1);

        friendService.acceptFriend(2L, 100L);

        verify(fcmAsyncService).sendAsyncTrackedNotification(
                eq(List.of(1L)),
                eq("receiver님이 친구 요청을 수락했어요."),
                eq("친구의 시간표를 확인하거나 반가운 인사를 건네보세요!"),
                eq(FcmMessageType.FRIEND),
                eq(100L),
                eq("/chat/list?category=친구")
        );
    }

    @Test
    @DisplayName("이미 처리된 친구 요청(조건부 UPDATE 0행)을 다시 수락하면 예외가 발생하고 FCM 알림이 중복 발송되지 않는다")
    void acceptFriend_alreadyAccepted_throwsAndDoesNotResendNotification() {
        Member requester = Member.builder().studentId("202000001").roles(List.of("ROLE_USER")).build();
        requester.updateNicknameAndFire("requester", 1L);
        ReflectionTestUtils.setField(requester, "id", 1L);

        Member receiver = Member.builder().studentId("202000002").roles(List.of("ROLE_USER")).build();
        receiver.updateNicknameAndFire("receiver", 2L);
        ReflectionTestUtils.setField(receiver, "id", 2L);

        Friend friend = Friend.builder().requester(requester).receiver(receiver).status(FriendStatus.ACCEPTED).build();
        ReflectionTestUtils.setField(friend, "id", 100L);

        when(friendRepository.findById(100L)).thenReturn(Optional.of(friend));
        when(friendRepository.updateStatusIfMatches(eq(100L), eq(FriendStatus.PENDING), eq(FriendStatus.ACCEPTED), any()))
                .thenReturn(0);

        kr.inuappcenterportal.inuportal.global.exception.ex.MyException ex =
                org.junit.jupiter.api.Assertions.assertThrows(
                        kr.inuappcenterportal.inuportal.global.exception.ex.MyException.class,
                        () -> friendService.acceptFriend(2L, 100L)
                );

        org.junit.jupiter.api.Assertions.assertEquals(
                kr.inuappcenterportal.inuportal.global.exception.ex.MyErrorCode.ALREADY_PROCESSED_FRIEND_REQUEST,
                ex.getErrorCode()
        );
        org.mockito.Mockito.verifyNoInteractions(fcmAsyncService);
    }

    @Test
    @DisplayName("친구 거절 시 FCM 알림을 전송하지 않아야 한다")
    void deleteFriend_reject_doesNotSendFcmNotification() {
        Member requester = Member.builder().studentId("202000001").roles(List.of("ROLE_USER")).build();
        requester.updateNicknameAndFire("requester", 1L);
        ReflectionTestUtils.setField(requester, "id", 1L);

        Member receiver = Member.builder().studentId("202000002").roles(List.of("ROLE_USER")).build();
        receiver.updateNicknameAndFire("receiver", 2L);
        ReflectionTestUtils.setField(receiver, "id", 2L);

        Friend friend = Friend.builder().requester(requester).receiver(receiver).status(FriendStatus.PENDING).build();
        ReflectionTestUtils.setField(friend, "id", 100L);

        when(friendRepository.findById(100L)).thenReturn(Optional.of(friend));

        friendService.deleteFriend(2L, 100L);

        verify(fcmAsyncService, never()).sendAsyncTrackedNotification(
                any(), any(), any(), any(), any(), any()
        );
        verify(friendRepository).delete(friend);
    }

    @Test
    @DisplayName("주변 친구 조회 실패 - 필수 파라미터 누락")
    void getNearbyFriends_missingParameters_throwsException() {
        kr.inuappcenterportal.inuportal.global.exception.ex.MyException ex =
                org.junit.jupiter.api.Assertions.assertThrows(
                        kr.inuappcenterportal.inuportal.global.exception.ex.MyException.class,
                        () -> friendService.getNearbyFriends(1L, null, 126.6321, 200)
                );
        org.junit.jupiter.api.Assertions.assertEquals(
                kr.inuappcenterportal.inuportal.global.exception.ex.MyErrorCode.REQUIRED_LOCATION_PARAMETER,
                ex.getErrorCode()
        );
    }

    @Test
    @DisplayName("주변 친구 조회 실패 - 위경도 범위 오류")
    void getNearbyFriends_invalidRange_throwsException() {
        kr.inuappcenterportal.inuportal.global.exception.ex.MyException ex =
                org.junit.jupiter.api.Assertions.assertThrows(
                        kr.inuappcenterportal.inuportal.global.exception.ex.MyException.class,
                        () -> friendService.getNearbyFriends(1L, 37.4638, 200.0, 200)
                );
        org.junit.jupiter.api.Assertions.assertEquals(
                kr.inuappcenterportal.inuportal.global.exception.ex.MyErrorCode.INVALID_LOCATION_VALUE,
                ex.getErrorCode()
        );
    }

    @Test
    @DisplayName("주변 친구 조회 실패 - 위치 노출 미동의")
    void getNearbyFriends_notAgreed_throwsException() {
        Member me = Member.builder().studentId("202000001").roles(List.of("ROLE_USER")).build();
        ReflectionTestUtils.setField(me, "id", 1L);
        // me has nearbyVisibility = false (default)

        when(memberRepository.findById(1L)).thenReturn(Optional.of(me));

        kr.inuappcenterportal.inuportal.global.exception.ex.MyException ex =
                org.junit.jupiter.api.Assertions.assertThrows(
                        kr.inuappcenterportal.inuportal.global.exception.ex.MyException.class,
                        () -> friendService.getNearbyFriends(1L, 37.4638, 126.6321, 200)
                );
        org.junit.jupiter.api.Assertions.assertEquals(
                kr.inuappcenterportal.inuportal.global.exception.ex.MyErrorCode.NEARBY_VISIBILITY_NOT_AGREED,
                ex.getErrorCode()
        );
    }

    @Test
    @DisplayName("주변 친구 조회 성공 - 반경 필터링, 친구/차단 제외, 거리순 정렬 검증")
    void getNearbyFriends_filtersAndSortsCorrectly() {
        // Me at (37.4638, 126.6321) with nearbyVisibility = true
        Member me = Member.builder().studentId("202000001").roles(List.of("ROLE_USER")).build();
        me.updateNearbyVisibility(true);
        ReflectionTestUtils.setField(me, "id", 1L);

        // Candidate 1: ~50m away (lat: 37.4642, lon: 126.6321) -> should be included
        Member closeUser = Member.builder().studentId("202000002").roles(List.of("ROLE_USER")).build();
        closeUser.updateNicknameAndFire("closeUser", 2L);
        closeUser.updateNearbyVisibility(true);
        closeUser.updateLocation(37.4642, 126.6321);
        ReflectionTestUtils.setField(closeUser, "id", 2L);

        // Candidate 2: ~100m away (lat: 37.4647, lon: 126.6321) -> should be included after candidate 1
        Member midUser = Member.builder().studentId("202000003").roles(List.of("ROLE_USER")).build();
        midUser.updateNicknameAndFire("midUser", 3L);
        midUser.updateNearbyVisibility(true);
        midUser.updateLocation(37.4647, 126.6321);
        ReflectionTestUtils.setField(midUser, "id", 3L);

        // Candidate 3: ~500m away -> outside 200m radius -> should be excluded
        Member farUser = Member.builder().studentId("202000004").roles(List.of("ROLE_USER")).build();
        farUser.updateNicknameAndFire("farUser", 4L);
        farUser.updateNearbyVisibility(true);
        farUser.updateLocation(37.4683, 126.6321);
        ReflectionTestUtils.setField(farUser, "id", 4L);

        // Candidate 4: ~60m away, but already friend -> should be excluded
        Member friendUser = Member.builder().studentId("202000005").roles(List.of("ROLE_USER")).build();
        friendUser.updateNicknameAndFire("friendUser", 5L);
        friendUser.updateNearbyVisibility(true);
        friendUser.updateLocation(37.4643, 126.6321);
        ReflectionTestUtils.setField(friendUser, "id", 5L);

        // Candidate 5: ~70m away, but blocked -> should be excluded
        Member blockedUser = Member.builder().studentId("202000006").roles(List.of("ROLE_USER")).build();
        blockedUser.updateNicknameAndFire("blockedUser", 6L);
        blockedUser.updateNearbyVisibility(true);
        blockedUser.updateLocation(37.4644, 126.6321);
        ReflectionTestUtils.setField(blockedUser, "id", 6L);

        when(memberRepository.findById(1L)).thenReturn(Optional.of(me));
        when(memberRepository.findActiveNearbyCandidates(any(), eq(1L)))
                .thenReturn(List.of(midUser, closeUser, farUser, friendUser, blockedUser));

        when(friendRepository.existsFriendship(1L, 2L, FriendStatus.ACCEPTED)).thenReturn(false);
        when(friendRepository.existsFriendship(1L, 3L, FriendStatus.ACCEPTED)).thenReturn(false);
        when(friendRepository.existsFriendship(1L, 4L, FriendStatus.ACCEPTED)).thenReturn(false);
        when(friendRepository.existsFriendship(1L, 5L, FriendStatus.ACCEPTED)).thenReturn(true);
        when(friendRepository.existsFriendship(1L, 6L, FriendStatus.ACCEPTED)).thenReturn(false);

        when(blockRepository.existsByBlockerAndBlocked(me, closeUser)).thenReturn(false);
        when(blockRepository.existsByBlockerAndBlocked(closeUser, me)).thenReturn(false);
        when(blockRepository.existsByBlockerAndBlocked(me, midUser)).thenReturn(false);
        when(blockRepository.existsByBlockerAndBlocked(midUser, me)).thenReturn(false);
        when(blockRepository.existsByBlockerAndBlocked(me, farUser)).thenReturn(false);
        when(blockRepository.existsByBlockerAndBlocked(farUser, me)).thenReturn(false);
        when(blockRepository.existsByBlockerAndBlocked(me, blockedUser)).thenReturn(true);

        List<kr.inuappcenterportal.inuportal.domain.member.dto.NearbyFriendResponseDto> result =
                friendService.getNearbyFriends(1L, 37.4638, 126.6321, 200);

        org.junit.jupiter.api.Assertions.assertEquals(2, result.size());
        org.junit.jupiter.api.Assertions.assertEquals(2L, result.get(0).memberId());
        org.junit.jupiter.api.Assertions.assertEquals("closeUser", result.get(0).nickname());
        org.junit.jupiter.api.Assertions.assertEquals(3L, result.get(1).memberId());
        org.junit.jupiter.api.Assertions.assertEquals("midUser", result.get(1).nickname());
        org.junit.jupiter.api.Assertions.assertTrue(result.get(0).distanceMeters() <= result.get(1).distanceMeters());
    }

    @Test
    @DisplayName("targetMemberId로 실명 동명이인 중 특정 회원에게 친구 요청을 보내며 알림은 실명으로 발송된다")
    void requestFriend_byTargetMemberId_usesRealName() {
        Member requester = Member.builder().studentId("202400001").roles(List.of("ROLE_USER")).build();
        requester.updateNicknameAndFire("별명갑", 1L);
        requester.updateRealName("김철수", kr.inuappcenterportal.inuportal.domain.member.enums.RealNameSource.PORTAL_SCRAPE);
        ReflectionTestUtils.setField(requester, "id", 1L);

        Member receiver = Member.builder().studentId("202400002").roles(List.of("ROLE_USER")).build();
        receiver.updateNicknameAndFire("별명을", 2L);
        receiver.updateRealName("홍길동", kr.inuappcenterportal.inuportal.domain.member.enums.RealNameSource.PORTAL_SCRAPE);
        ReflectionTestUtils.setField(receiver, "id", 2L);

        FriendRequestDto dto = new FriendRequestDto();
        ReflectionTestUtils.setField(dto, "targetMemberId", 2L);

        when(memberRepository.findById(1L)).thenReturn(Optional.of(requester));
        when(memberRepository.findById(2L)).thenReturn(Optional.of(receiver));
        when(friendRepository.existsByRequesterAndReceiver(requester, receiver)).thenReturn(false);
        when(friendRepository.existsByRequesterAndReceiver(receiver, requester)).thenReturn(false);
        when(blockRepository.existsByBlockerAndBlocked(requester, receiver)).thenReturn(false);
        when(blockRepository.existsByBlockerAndBlocked(receiver, requester)).thenReturn(false);
        when(friendRepository.save(any(Friend.class))).thenAnswer(inv -> {
            Friend f = inv.getArgument(0);
            ReflectionTestUtils.setField(f, "id", 55L);
            return f;
        });

        friendService.requestFriend(1L, dto);

        verify(fcmAsyncService).sendAsyncTrackedNotification(
                eq(List.of(2L)),
                eq("김철수님이 친구 요청을 보냈어요."),
                eq("수락하고 서로의 시간표를 확인해보세요!"),
                eq(FcmMessageType.FRIEND),
                eq(55L),
                eq("/chat/list?category=친구")
        );
    }

    @Test
    @DisplayName("targetMemberId와 nickname이 모두 비어 있으면 INVALID_INPUT 예외가 발생한다")
    void requestFriend_emptyTarget_throwsInvalidInput() {
        Member requester = Member.builder().studentId("202400001").roles(List.of("ROLE_USER")).build();
        ReflectionTestUtils.setField(requester, "id", 1L);
        when(memberRepository.findById(1L)).thenReturn(Optional.of(requester));

        FriendRequestDto dto = new FriendRequestDto();

        kr.inuappcenterportal.inuportal.global.exception.ex.MyException ex =
                org.junit.jupiter.api.Assertions.assertThrows(
                        kr.inuappcenterportal.inuportal.global.exception.ex.MyException.class,
                        () -> friendService.requestFriend(1L, dto)
                );
        org.junit.jupiter.api.Assertions.assertEquals(
                kr.inuappcenterportal.inuportal.global.exception.ex.MyErrorCode.INVALID_INPUT,
                ex.getErrorCode()
        );
    }

    @Test
    @DisplayName("동명이인 후보 검색은 차단 회원을 제외하고 통합 학과명과 친구 상태를 함께 반환한다")
    void searchFriendCandidates_handlesHomonymsBlockAndDepartment() {
        Member me = Member.builder().studentId("202400001").roles(List.of("ROLE_USER")).build();
        ReflectionTestUtils.setField(me, "id", 1L);

        Member homonym1 = Member.builder().studentId("202401111").roles(List.of("ROLE_USER")).build();
        homonym1.updateNicknameAndFire("컴공길동", 1L);
        homonym1.updateRealName("홍길동", kr.inuappcenterportal.inuportal.domain.member.enums.RealNameSource.PORTAL_SCRAPE);
        homonym1.updateSchoolDepartment(kr.inuappcenterportal.inuportal.domain.department.model.SchoolDepartment.create("0000077", "컴퓨터공학부", 2026, "1"));
        ReflectionTestUtils.setField(homonym1, "id", 2L);

        Member homonym2 = Member.builder().studentId("202302222").roles(List.of("ROLE_USER")).build();
        homonym2.updateNicknameAndFire("경영길동", 2L);
        homonym2.updateRealName("홍길동", kr.inuappcenterportal.inuportal.domain.member.enums.RealNameSource.PORTAL_SCRAPE);
        homonym2.updateSchoolDepartment(kr.inuappcenterportal.inuportal.domain.department.model.SchoolDepartment.create("JA01", "경영학부", 2026, "1"));
        ReflectionTestUtils.setField(homonym2, "id", 3L);

        Member blockedHomonym = Member.builder().studentId("202203333").roles(List.of("ROLE_USER")).build();
        blockedHomonym.updateRealName("홍길동", kr.inuappcenterportal.inuportal.domain.member.enums.RealNameSource.PORTAL_SCRAPE);
        ReflectionTestUtils.setField(blockedHomonym, "id", 4L);

        Friend accepted = Friend.builder().requester(me).receiver(homonym1).status(FriendStatus.ACCEPTED).build();
        ReflectionTestUtils.setField(accepted, "id", 77L);

        when(memberRepository.findById(1L)).thenReturn(Optional.of(me));
        when(memberRepository.searchFriendCandidates(eq("홍길동"), eq(1L), any()))
                .thenReturn(List.of(homonym1, homonym2, blockedHomonym));
        when(blockRepository.findAllByBlocker(me))
                .thenReturn(List.of(kr.inuappcenterportal.inuportal.domain.member.model.Block.builder().blocker(me).blocked(blockedHomonym).build()));
        when(blockRepository.existsByBlockerAndBlocked(homonym1, me)).thenReturn(false);
        when(blockRepository.existsByBlockerAndBlocked(homonym2, me)).thenReturn(false);
        when(friendRepository.findFriendshipsWithTargets(eq(1L), eq(List.of(2L, 3L)), eq(FriendStatus.ACCEPTED)))
                .thenReturn(List.of(accepted));
        when(friendRepository.findFriendshipsWithTargets(eq(1L), eq(List.of(2L, 3L)), eq(FriendStatus.PENDING)))
                .thenReturn(List.of());

        List<kr.inuappcenterportal.inuportal.domain.member.dto.FriendSearchCandidateResponseDto> result =
                friendService.searchFriendCandidates(1L, "홍길동");

        org.junit.jupiter.api.Assertions.assertEquals(2, result.size());
        org.junit.jupiter.api.Assertions.assertEquals("컴퓨터공학부", result.get(0).department());
        org.junit.jupiter.api.Assertions.assertEquals("홍길동", result.get(0).realName());
        org.junit.jupiter.api.Assertions.assertEquals("홍길동", result.get(0).nickname());
        org.junit.jupiter.api.Assertions.assertEquals("ACCEPTED", result.get(0).friendStatus());
        org.junit.jupiter.api.Assertions.assertEquals(77L, result.get(0).friendId());

        org.junit.jupiter.api.Assertions.assertEquals("경영학부", result.get(1).department());
        org.junit.jupiter.api.Assertions.assertEquals("NONE", result.get(1).friendStatus());
        org.junit.jupiter.api.Assertions.assertNull(result.get(1).friendId());
    }
}
