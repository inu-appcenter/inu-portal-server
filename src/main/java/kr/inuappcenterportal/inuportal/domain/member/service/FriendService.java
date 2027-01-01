package kr.inuappcenterportal.inuportal.domain.member.service;

import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatRoom;
import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatRoomMember;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatMemberStatus;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatRoomMemberRepository;
import kr.inuappcenterportal.inuportal.domain.firebase.enums.FcmMessageType;
import kr.inuappcenterportal.inuportal.domain.firebase.service.FcmAsyncService;
import kr.inuappcenterportal.inuportal.domain.member.dto.FriendAliasRequestDto;
import kr.inuappcenterportal.inuportal.domain.member.dto.FriendRequestDto;
import kr.inuappcenterportal.inuportal.domain.member.dto.FriendResponseDto;
import kr.inuappcenterportal.inuportal.domain.member.dto.MemberProfileResponseDto;
import kr.inuappcenterportal.inuportal.domain.member.dto.NearbyFriendResponseDto;
import kr.inuappcenterportal.inuportal.domain.member.enums.FriendStatus;
import kr.inuappcenterportal.inuportal.domain.member.model.Friend;
import kr.inuappcenterportal.inuportal.domain.member.model.Member;
import kr.inuappcenterportal.inuportal.domain.member.repository.BlockRepository;
import kr.inuappcenterportal.inuportal.domain.member.repository.FriendRepository;
import kr.inuappcenterportal.inuportal.domain.member.repository.MemberRepository;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyErrorCode;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class FriendService {

    private final FriendRepository friendRepository;
    private final MemberRepository memberRepository;
    private final BlockRepository blockRepository;
    private final ChatRoomMemberRepository chatRoomMemberRepository;
    private final FcmAsyncService fcmAsyncService;

    @Transactional
    public void requestFriend(Long memberId, FriendRequestDto requestDto) {
        Member requester = memberRepository.findById(memberId)
                .orElseThrow(() -> new MyException(MyErrorCode.USER_NOT_FOUND));

        Member receiver;
        if (requestDto.getChatRoomMemberId() != null) {
            ChatRoomMember targetChatMember = chatRoomMemberRepository.findById(requestDto.getChatRoomMemberId())
                    .orElseThrow(() -> new MyException(MyErrorCode.NOT_CHATROOM_MEMBER));
            ChatRoom chatRoom = targetChatMember.getChatRoom();
            boolean isSameRoomJoined = chatRoomMemberRepository.existsByChatRoomIdAndMemberIdAndStatus(
                    chatRoom.getId(), memberId, ChatMemberStatus.JOINED);
            if (!isSameRoomJoined || targetChatMember.getStatus() != ChatMemberStatus.JOINED) {
                throw new MyException(MyErrorCode.NOT_CHATROOM_MEMBER);
            }
            if (chatRoom.getResolvedIdentityMode().isAnonymous()) {
                throw new MyException(MyErrorCode.INVALID_INPUT);
            }
            Member target = targetChatMember.getMember();
            if (target == null || target.isWithdrawn()) {
                throw new MyException(MyErrorCode.USER_NOT_FOUND);
            }
            if (chatRoom.isOfficial() && target.getRoles() != null && target.getRoles().contains("ROLE_ADMIN")) {
                throw new MyException(MyErrorCode.INVALID_OFFICIAL_CHAT_TARGET);
            }
            receiver = target;
        } else if (requestDto.getTargetMemberId() != null) {
            receiver = memberRepository.findById(requestDto.getTargetMemberId())
                    .filter(m -> !m.isWithdrawn())
                    .orElseThrow(() -> new MyException(MyErrorCode.USER_NOT_FOUND));
        } else if (requestDto.getNickname() != null && !requestDto.getNickname().isBlank()) {
            receiver = memberRepository.findByNicknameAndDeletedAtIsNull(requestDto.getNickname())
                    .orElseThrow(() -> new MyException(MyErrorCode.USER_NOT_FOUND));
        } else {
            throw new MyException(MyErrorCode.INVALID_INPUT);
        }

        if (requester.getId().equals(receiver.getId())) {
            throw new MyException(MyErrorCode.NOT_SELF_FRIEND_REQUEST);
        }

        if (friendRepository.existsByRequesterAndReceiver(requester, receiver) ||
                friendRepository.existsByRequesterAndReceiver(receiver, requester)) {
            throw new MyException(MyErrorCode.ALREADY_FRIEND_OR_REQUESTED);
        }

        if (blockRepository.existsByBlockerAndBlocked(requester, receiver) ||
                blockRepository.existsByBlockerAndBlocked(receiver, requester)) {
            throw new MyException(MyErrorCode.USER_NOT_FOUND);
        }

        Friend friend = Friend.builder()
                .requester(requester)
                .receiver(receiver)
                .status(FriendStatus.PENDING)
                .build();
        friendRepository.save(friend);
        fcmAsyncService.sendAsyncTrackedNotification(
                List.of(receiver.getId()),
                requester.getDisplayName() + "님이 친구 요청을 보냈어요.",
                "수락하고 서로의 시간표를 확인해보세요!",
                FcmMessageType.FRIEND,
                friend.getId(),
                "/chat/list?category=친구"
        );
    }

    @Transactional(readOnly = true)
    public List<FriendResponseDto> getPendingRequests(Long memberId) {
        Member receiver = memberRepository.findById(memberId)
                .orElseThrow(() -> new MyException(MyErrorCode.USER_NOT_FOUND));

        List<Friend> requests = friendRepository.findAllByReceiverAndStatus(receiver, FriendStatus.PENDING);

        return requests.stream().map(f -> FriendResponseDto.builder()
                .friendId(f.getId())
                .nickname(f.getRequester().getDisplayName())
                .realName(f.getRequester().getDisplayName())
                .studentId(f.getRequester().getMaskedStudentId())
                .fireId(f.getRequester().getFireId())
                .department(f.getRequester().getResolvedDepartmentName())
                .build()
        ).collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<FriendResponseDto> getSentPendingRequests(Long memberId) {
        Member requester = memberRepository.findById(memberId)
                .orElseThrow(() -> new MyException(MyErrorCode.USER_NOT_FOUND));

        List<Friend> requests = friendRepository.findAllByRequesterAndStatus(requester, FriendStatus.PENDING);

        // 수락 전에는 상대의 실명·학과·학번을 노출하지 않는다.
        return requests.stream().map(f -> FriendResponseDto.builder()
                .friendId(f.getId())
                .nickname(f.getReceiver().getNickname())
                .realName(null)
                .studentId(null)
                .fireId(f.getReceiver().getFireId())
                .department(null)
                .build()
        ).collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public FriendResponseDto searchMemberByNickname(Long memberId, String nickname) {
        Member requester = memberRepository.findById(memberId)
                .orElseThrow(() -> new MyException(MyErrorCode.USER_NOT_FOUND));
        Member target = memberRepository.findByNicknameAndDeletedAtIsNull(nickname)
                .orElseThrow(() -> new MyException(MyErrorCode.USER_NOT_FOUND));

        if (blockRepository.existsByBlockerAndBlocked(requester, target) ||
                blockRepository.existsByBlockerAndBlocked(target, requester)) {
            throw new MyException(MyErrorCode.USER_NOT_FOUND);
        }

        // 닉네임 -> 실명·학과·학번 역추적 방지를 위해 수락 전에는 닉네임과 횃불이만 반환한다.
        return FriendResponseDto.builder()
                .friendMemberId(target.getId())
                .nickname(target.getNickname())
                .realName(null)
                .studentId(null)
                .fireId(target.getFireId())
                .department(null)
                .build();
    }

    @Transactional
    public void acceptFriend(Long memberId, Long friendId) {
        Friend friend = friendRepository.findById(friendId)
                .orElseThrow(() -> new MyException(MyErrorCode.NOT_FOUND_FRIEND_REQUEST));

        if (!friend.getReceiver().getId().equals(memberId)) {
            throw new MyException(MyErrorCode.HAS_NOT_FRIEND_AUTHORIZATION);
        }

        // 연타·동시 재시도로 같은 요청이 두 번 들어오면 수락도 "친구 수락" 알림도 두 번 일어난다.
        // 상태를 읽고 확인하면 두 요청이 모두 PENDING을 읽을 수 있어, 조건부 UPDATE로 한 요청만 통과시킨다.
        // 그 사이 요청이 취소(삭제)됐어도 0행이라 같은 예외로 막힌다.
        int updated = friendRepository.updateStatusIfMatches(
                friendId, FriendStatus.PENDING, FriendStatus.ACCEPTED, LocalDateTime.now());
        if (updated == 0) {
            throw new MyException(MyErrorCode.ALREADY_PROCESSED_FRIEND_REQUEST);
        }

        Long requesterId = friend.getRequester().getId();
        String receiverDisplayName = friend.getReceiver().getDisplayName();
        // 커밋된 뒤에 보낸다. 비동기 발송은 별도 스레드·트랜잭션이라, 바로 호출하면 이 수락이
        // 롤백돼도 알림이 나간다.
        runAfterCommit(() -> fcmAsyncService.sendAsyncTrackedNotification(
                List.of(requesterId),
                receiverDisplayName + "님이 친구 요청을 수락했어요.",
                "친구의 시간표를 확인하거나 반가운 인사를 건네보세요!",
                FcmMessageType.FRIEND,
                friendId,
                "/chat/list?category=친구"
        ));
    }

    private static void runAfterCommit(Runnable task) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            task.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                task.run();
            }
        });
    }

    @Transactional
    public void deleteFriend(Long memberId, Long friendId) {
        Friend friend = friendRepository.findById(friendId)
                .orElseThrow(() -> new MyException(MyErrorCode.NOT_FOUND_FRIEND_REQUEST));

        if (!friend.getRequester().getId().equals(memberId) && !friend.getReceiver().getId().equals(memberId)) {
            throw new MyException(MyErrorCode.HAS_NOT_FRIEND_AUTHORIZATION);
        }

        friendRepository.delete(friend);
    }

    @Transactional
    public void rejectFriend(Long memberId, Long friendId) {
        Friend friend = friendRepository.findById(friendId)
                .orElseThrow(() -> new MyException(MyErrorCode.NOT_FOUND_FRIEND_REQUEST));

        if (!friend.getReceiver().getId().equals(memberId)) {
            throw new MyException(MyErrorCode.HAS_NOT_FRIEND_AUTHORIZATION);
        }

        if (friend.getStatus() != FriendStatus.PENDING) {
            throw new MyException(MyErrorCode.ALREADY_PROCESSED_FRIEND_REQUEST);
        }

        friendRepository.delete(friend);
    }

    @Transactional
    public void cancelFriendRequest(Long memberId, Long friendId) {
        Friend friend = friendRepository.findById(friendId)
                .orElseThrow(() -> new MyException(MyErrorCode.NOT_FOUND_FRIEND_REQUEST));

        if (!friend.getRequester().getId().equals(memberId)) {
            throw new MyException(MyErrorCode.HAS_NOT_FRIEND_AUTHORIZATION);
        }

        if (friend.getStatus() != FriendStatus.PENDING) {
            throw new MyException(MyErrorCode.ALREADY_PROCESSED_FRIEND_REQUEST);
        }

        friendRepository.delete(friend);
    }

    @Transactional(readOnly = true)
    public List<FriendResponseDto> getFriendList(Long memberId) {
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new MyException(MyErrorCode.USER_NOT_FOUND));

        List<Friend> sent = friendRepository.findAllByRequesterAndStatus(member, FriendStatus.ACCEPTED);
        List<Friend> received = friendRepository.findAllByReceiverAndStatus(member, FriendStatus.ACCEPTED);

        List<FriendResponseDto> list = sent.stream().map(f -> FriendResponseDto.builder()
                .friendId(f.getId())
                .friendMemberId(f.getReceiver().getId())
                .nickname(f.getReceiver().getDisplayName())
                .realName(f.getReceiver().getDisplayName())
                .studentId(f.getReceiver().getMaskedStudentId())
                .fireId(f.getReceiver().getFireId())
                .friendAlias(f.getRequesterAlias())
                .department(f.getReceiver().getResolvedDepartmentName())
                .build()
        ).collect(Collectors.toList());

        list.addAll(received.stream().map(f -> FriendResponseDto.builder()
                .friendId(f.getId())
                .friendMemberId(f.getRequester().getId())
                .nickname(f.getRequester().getDisplayName())
                .realName(f.getRequester().getDisplayName())
                .studentId(f.getRequester().getMaskedStudentId())
                .fireId(f.getRequester().getFireId())
                .friendAlias(f.getReceiverAlias())
                .department(f.getRequester().getResolvedDepartmentName())
                .build()
        ).collect(Collectors.toList()));

        return list;
    }

    @Transactional
    public void updateFriendAlias(Long memberId, Long friendId, FriendAliasRequestDto requestDto) {
        Friend friend = friendRepository.findById(friendId)
                .orElseThrow(() -> new MyException(MyErrorCode.NOT_FOUND_FRIEND_REQUEST));

        if (!friend.getRequester().getId().equals(memberId) && !friend.getReceiver().getId().equals(memberId)) {
            throw new MyException(MyErrorCode.HAS_NOT_FRIEND_AUTHORIZATION);
        }

        if (friend.getStatus() != FriendStatus.ACCEPTED) {
            throw new MyException(MyErrorCode.NOT_FRIEND);
        }

        friend.updateAlias(memberId, requestDto.getAlias());
    }

    public String getFriendAlias(Long viewerId, Member target) {
        Member viewer = memberRepository.findById(viewerId).orElse(null);
        if (viewer == null || target == null) return null;

        return friendRepository.findByRequesterAndReceiver(viewer, target)
                .filter(f -> f.getStatus() == FriendStatus.ACCEPTED)
                .map(Friend::getRequesterAlias)
                .orElseGet(() -> friendRepository.findByRequesterAndReceiver(target, viewer)
                        .filter(f -> f.getStatus() == FriendStatus.ACCEPTED)
                        .map(Friend::getReceiverAlias)
                        .orElse(null));
    }

    @Transactional(readOnly = true)
    public MemberProfileResponseDto getFriendProfile(Long viewerId, Long friendId) {
        Friend friend = friendRepository.findById(friendId)
                .orElseThrow(() -> new MyException(MyErrorCode.NOT_FOUND_FRIEND_REQUEST));

        if (!friend.getRequester().getId().equals(viewerId) && !friend.getReceiver().getId().equals(viewerId)) {
            throw new MyException(MyErrorCode.HAS_NOT_FRIEND_AUTHORIZATION);
        }

        if (friend.getStatus() != FriendStatus.ACCEPTED) {
            throw new MyException(MyErrorCode.NOT_FRIEND);
        }

        Member target = friend.getRequester().getId().equals(viewerId) ? friend.getReceiver() : friend.getRequester();
        Member viewer = friend.getRequester().getId().equals(viewerId) ? friend.getRequester() : friend.getReceiver();

        if (blockRepository.existsByBlockerAndBlocked(target, viewer) ||
                blockRepository.existsByBlockerAndBlocked(viewer, target)) {
            throw new MyException(MyErrorCode.USER_NOT_FOUND);
        }

        String friendAlias = friend.getRequester().getId().equals(viewerId) ? friend.getRequesterAlias() : friend.getReceiverAlias();

        return MemberProfileResponseDto.builder()
                .memberId(target.getId())
                .nickname(target.getDisplayName())
                .realName(target.getDisplayName())
                .fireId(target.getFireId())
                .department(target.getDepartment())
                .departmentName(target.getResolvedDepartmentName())
                .maskedStudentId(target.getMaskedStudentId())
                .friendStatus("ACCEPTED")
                .friendAlias(friendAlias)
                .friendId(friend.getId())
                .build();
    }

    // 친구관계 양방향 확인 메서드
    private boolean isAcceptedFriend(Long memberId, Long targetMemberId) {
        if (memberId == null || targetMemberId == null) {
            return false;
        }


        return friendRepository.existsFriendship(
                memberId,
                targetMemberId,
                FriendStatus.ACCEPTED
        );
    }

    // 친구 관계 및 차단 관계 검증 메서드
    @Transactional(readOnly = true)
    public boolean isReadableFriend(Long memberId, Long targetMemberId) {
        if (!isAcceptedFriend(memberId, targetMemberId)) {
            return false;
        }

        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new MyException(MyErrorCode.USER_NOT_FOUND));

        Member target = memberRepository.findById(targetMemberId)
                .orElseThrow(() -> new MyException(MyErrorCode.USER_NOT_FOUND));

        return !blockRepository.existsByBlockerAndBlocked(member, target)
                && !blockRepository.existsByBlockerAndBlocked(target, member);
    }

    private static final int DEFAULT_NEARBY_RADIUS_METERS = 200;
    private static final long NEARBY_LOCATION_TTL_MINUTES = 5L;
    private static final double EARTH_RADIUS_METERS = 6371000.0;

    @Transactional(readOnly = true)
    public List<NearbyFriendResponseDto> getNearbyFriends(Long memberId, Double latitude, Double longitude, Integer radiusMeters) {
        if (latitude == null || longitude == null) {
            throw new MyException(MyErrorCode.REQUIRED_LOCATION_PARAMETER);
        }
        if (latitude < -90.0 || latitude > 90.0 || longitude < -180.0 || longitude > 180.0) {
            throw new MyException(MyErrorCode.INVALID_LOCATION_VALUE);
        }

        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new MyException(MyErrorCode.USER_NOT_FOUND));

        if (!Boolean.TRUE.equals(member.getNearbyVisibility())) {
            throw new MyException(MyErrorCode.NEARBY_VISIBILITY_NOT_AGREED);
        }

        int effectiveRadius = (radiusMeters == null || radiusMeters <= 0) ? DEFAULT_NEARBY_RADIUS_METERS : radiusMeters;
        LocalDateTime cutoffTime = LocalDateTime.now().minusMinutes(NEARBY_LOCATION_TTL_MINUTES);

        List<Member> candidates = memberRepository.findActiveNearbyCandidates(cutoffTime, member.getId());

        List<NearbyFriendResponseDto> result = new ArrayList<>();
        for (Member candidate : candidates) {
            if (isAcceptedFriend(member.getId(), candidate.getId())) {
                continue;
            }
            if (blockRepository.existsByBlockerAndBlocked(member, candidate) ||
                    blockRepository.existsByBlockerAndBlocked(candidate, member)) {
                continue;
            }

            double distance = calculateDistanceInMeters(latitude, longitude, candidate.getLatitude(), candidate.getLongitude());
            long distanceMeters = Math.round(distance);

            if (distanceMeters <= effectiveRadius) {
                result.add(NearbyFriendResponseDto.builder()
                        .memberId(candidate.getId())
                        .nickname(candidate.getDisplayName())
                        .realName(candidate.getDisplayName())
                        .studentId(candidate.getMaskedStudentId())
                        .department(candidate.getResolvedDepartmentName())
                        .fireId(candidate.getFireId())
                        .distanceMeters(distanceMeters)
                        .build());
            }
        }

        result.sort(Comparator.comparingLong(NearbyFriendResponseDto::distanceMeters));
        return result;
    }

    private double calculateDistanceInMeters(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return EARTH_RADIUS_METERS * c;
    }
}
