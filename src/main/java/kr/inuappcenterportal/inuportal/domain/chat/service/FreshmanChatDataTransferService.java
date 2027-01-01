package kr.inuappcenterportal.inuportal.domain.chat.service;

import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatMessageReactionRepository;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatMessageRepository;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatRoomMemberRepository;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatRoomRepository;
import kr.inuappcenterportal.inuportal.domain.member.model.Friend;
import kr.inuappcenterportal.inuportal.domain.member.model.Member;
import kr.inuappcenterportal.inuportal.domain.member.repository.BlockRepository;
import kr.inuappcenterportal.inuportal.domain.member.repository.FriendInviteCodeRepository;
import kr.inuappcenterportal.inuportal.domain.member.repository.FriendRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 신입생-정식학번 계정 병합/삭제 직전에 채팅·친구·차단·초대코드 FK를
 * 충돌 없이 이관·정리해 Member 삭제 시 FK 제약조건 위반(500)을 방지한다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FreshmanChatDataTransferService {

    private final ChatRoomRepository chatRoomRepository;
    private final ChatRoomMemberRepository chatRoomMemberRepository;
    private final ChatMessageRepository chatMessageRepository;
    private final ChatMessageReactionRepository reactionRepository;
    private final FriendRepository friendRepository;
    private final FriendInviteCodeRepository friendInviteCodeRepository;
    private final BlockRepository blockRepository;

    @Transactional
    public void transferAndCleanupMemberData(Member source, Member target) {
        if (source == null || target == null || source.getId().equals(target.getId())) {
            return;
        }
        Long sourceId = source.getId();
        Long targetId = target.getId();

        // 1. 채팅방 방장/메시지 발신자 이관
        chatRoomRepository.transferCreator(source, target);
        chatMessageRepository.transferSender(source, target);

        // 2. 채팅방 참여 이관 (중복 방은 source 쪽 행만 제거)
        chatRoomMemberRepository.deleteConflictingBySourceAndTarget(source, target);
        chatRoomMemberRepository.transferMember(source, target);

        // 3. 메시지 리액션 이관 (동일 메시지·이모지 중복은 source 쪽 행만 제거)
        reactionRepository.deleteConflictingBySourceAndTarget(sourceId, targetId);
        reactionRepository.transferMemberId(sourceId, targetId);

        // 4. 친구 관계 이관 (자기 자신 및 중복 상대는 제거)
        transferFriends(source, target);

        // 5. 초대 코드·차단 데이터 정리
        friendInviteCodeRepository.deleteAllByMemberIdForWithdrawal(sourceId);
        blockRepository.deleteAllByMemberIdForWithdrawal(sourceId);

        log.info("[FreshmanChatTransfer] transferred chat/friend data from member({}) to member({})", sourceId, targetId);
    }

    private void transferFriends(Member source, Member target) {
        Long targetId = target.getId();
        List<Friend> targetFriends = friendRepository.findAllByMember(target);
        Set<Long> targetCounterpartIds = new HashSet<>();
        for (Friend tf : targetFriends) {
            Long otherId = tf.getRequester().getId().equals(targetId)
                    ? tf.getReceiver().getId()
                    : tf.getRequester().getId();
            targetCounterpartIds.add(otherId);
        }

        List<Friend> sourceFriends = friendRepository.findAllByMember(source);
        for (Friend sf : sourceFriends) {
            boolean sourceIsRequester = sf.getRequester().getId().equals(source.getId());
            Member other = sourceIsRequester ? sf.getReceiver() : sf.getRequester();
            Long otherId = other.getId();

            if (otherId.equals(targetId) || targetCounterpartIds.contains(otherId)) {
                friendRepository.delete(sf);
                continue;
            }
            Friend migrated = Friend.builder()
                    .requester(sourceIsRequester ? target : other)
                    .receiver(sourceIsRequester ? other : target)
                    .status(sf.getStatus())
                    .build();
            if (sf.getRequesterAlias() != null) {
                migrated.updateAlias(migrated.getRequester().getId(), sf.getRequesterAlias());
            }
            if (sf.getReceiverAlias() != null) {
                migrated.updateAlias(migrated.getReceiver().getId(), sf.getReceiverAlias());
            }
            friendRepository.save(migrated);
            friendRepository.delete(sf);
            targetCounterpartIds.add(otherId);
        }
        friendRepository.flush();
    }
}
