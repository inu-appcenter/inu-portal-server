package kr.inuappcenterportal.inuportal.chat;

import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatRoomAutoJoinRule;
import kr.inuappcenterportal.inuportal.domain.chat.enums.AutoJoinTargetType;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatMessageReactionRepository;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatMessageRepository;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatRoomMemberRepository;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatRoomRepository;
import kr.inuappcenterportal.inuportal.domain.chat.service.FreshmanChatDataTransferService;
import kr.inuappcenterportal.inuportal.domain.member.enums.FriendStatus;
import kr.inuappcenterportal.inuportal.domain.member.enums.MemberType;
import kr.inuappcenterportal.inuportal.domain.member.model.Friend;
import kr.inuappcenterportal.inuportal.domain.member.model.Member;
import kr.inuappcenterportal.inuportal.domain.member.repository.BlockRepository;
import kr.inuappcenterportal.inuportal.domain.member.repository.FriendInviteCodeRepository;
import kr.inuappcenterportal.inuportal.domain.member.repository.FriendRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class FreshmanChatDataTransferServiceTest {

    @Mock private ChatRoomRepository chatRoomRepository;
    @Mock private ChatRoomMemberRepository chatRoomMemberRepository;
    @Mock private ChatMessageRepository chatMessageRepository;
    @Mock private ChatMessageReactionRepository reactionRepository;
    @Mock private FriendRepository friendRepository;
    @Mock private FriendInviteCodeRepository friendInviteCodeRepository;
    @Mock private BlockRepository blockRepository;

    private Member member(Long id, String studentId, MemberType type, LocalDateTime expiresAt) {
        Member m = Member.builder().studentId(studentId).roles(List.of("ROLE_USER")).build();
        ReflectionTestUtils.setField(m, "id", id);
        ReflectionTestUtils.setField(m, "memberType", type);
        ReflectionTestUtils.setField(m, "freshmanExpiresAt", expiresAt);
        ReflectionTestUtils.setField(m, "intipJoinedAt", LocalDateTime.now());
        return m;
    }

    @Test
    @DisplayName("ADMISSION_YEAR 규칙은 수험번호 FRESHMAN(freshmanExpiresAt 연도)과 포털 학번 STUDENT를 모두 매칭한다")
    void admissionYearMatchesBothFreshmanAndPortalStudent() {
        ChatRoomAutoJoinRule rule2026 = ChatRoomAutoJoinRule.builder()
                .targetType(AutoJoinTargetType.ADMISSION_YEAR)
                .targetValue("2026")
                .autoJoinEnabled(true)
                .discoverable(false)
                .build();

        Member freshman2026 = member(1L, "FRESHMAN_TMP_1", MemberType.FRESHMAN, LocalDateTime.of(2026, 3, 31, 23, 59, 59));
        Member freshman2027 = member(2L, "FRESHMAN_TMP_2", MemberType.FRESHMAN, LocalDateTime.of(2027, 3, 31, 23, 59, 59));
        Member portal2026 = member(3L, "202601234", MemberType.STUDENT, null);
        Member portal2025 = member(4L, "202501234", MemberType.STUDENT, null);

        assertThat(rule2026.matchesMember(freshman2026)).isTrue();
        assertThat(rule2026.matchesMember(portal2026)).isTrue();
        assertThat(rule2026.matchesMember(freshman2027)).isFalse();
        assertThat(rule2026.matchesMember(portal2025)).isFalse();
    }

    @Test
    @DisplayName("계정 병합 시 채팅·리액션·친구(중복/자기 자신 제거)·차단·초대코드 FK를 충돌 없이 이관/정리한다")
    void transferAndCleanupMemberData_transfersNonConflictingAndCleansDuplicates() {
        FreshmanChatDataTransferService service = new FreshmanChatDataTransferService(
                chatRoomRepository,
                chatRoomMemberRepository,
                chatMessageRepository,
                reactionRepository,
                friendRepository,
                friendInviteCodeRepository,
                blockRepository
        );

        Member source = member(10L, "FRESHMAN_10", MemberType.FRESHMAN, LocalDateTime.of(2026, 3, 31, 23, 59, 59));
        Member target = member(20L, "202601234", MemberType.STUDENT, null);
        Member otherUnique = member(30L, "202609999", MemberType.STUDENT, null);
        Member otherDuplicate = member(40L, "202608888", MemberType.STUDENT, null);

        Friend selfFriend = Friend.builder().requester(source).receiver(target).status(FriendStatus.ACCEPTED).build();
        Friend dupFriend = Friend.builder().requester(source).receiver(otherDuplicate).status(FriendStatus.ACCEPTED).build();
        Friend uniqueFriend = Friend.builder().requester(source).receiver(otherUnique).status(FriendStatus.ACCEPTED).build();
        Friend existingTargetDup = Friend.builder().requester(target).receiver(otherDuplicate).status(FriendStatus.ACCEPTED).build();

        when(friendRepository.findAllByMember(target)).thenReturn(List.of(existingTargetDup));
        when(friendRepository.findAllByMember(source)).thenReturn(List.of(selfFriend, dupFriend, uniqueFriend));

        service.transferAndCleanupMemberData(source, target);

        verify(chatRoomRepository).transferCreator(source, target);
        verify(chatMessageRepository).transferSender(source, target);
        verify(chatRoomMemberRepository).deleteConflictingBySourceAndTarget(source, target);
        verify(chatRoomMemberRepository).transferMember(source, target);
        verify(reactionRepository).deleteConflictingBySourceAndTarget(10L, 20L);
        verify(reactionRepository).transferMemberId(10L, 20L);
        verify(friendInviteCodeRepository).deleteAllByMemberIdForWithdrawal(10L);
        verify(blockRepository).deleteAllByMemberIdForWithdrawal(10L);
        verify(friendRepository, times(1)).save(any(Friend.class));
        verify(friendRepository, times(3)).delete(any(Friend.class));
        verify(friendRepository).flush();
    }
}
