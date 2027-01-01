package kr.inuappcenterportal.inuportal.domain.chat.service;

import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatMessage;
import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatMessageReaction;
import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatRoom;
import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatRoomMember;
import kr.inuappcenterportal.inuportal.domain.chat.dto.ChatMessageReactionDetailDto;
import kr.inuappcenterportal.inuportal.domain.chat.dto.ChatReactionSummaryDto;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatIdentityMode;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatMemberStatus;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatRoomType;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatMessageReactionRepository;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatMessageRepository;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatRoomMemberRepository;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatRoomRepository;
import kr.inuappcenterportal.inuportal.domain.member.model.Member;
import kr.inuappcenterportal.inuportal.domain.member.repository.MemberRepository;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyErrorCode;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyException;
import lombok.RequiredArgsConstructor;
import org.springframework.messaging.simp.SimpMessageSendingOperations;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ChatMessageReactionService {

    public static final List<String> ALLOWED_EMOJIS = List.of("❤️", "👍", "😄", "😂", "😮", "😢");
    private static final Set<String> ALLOWED_EMOJI_SET = new HashSet<>(ALLOWED_EMOJIS);

    private final ChatRoomRepository chatRoomRepository;
    private final ChatRoomMemberRepository chatRoomMemberRepository;
    private final ChatMessageRepository chatMessageRepository;
    private final ChatMessageReactionRepository reactionRepository;
    private final MemberRepository memberRepository;
    private final ChatRedisService chatRedisService;
    private final SimpMessageSendingOperations messagingTemplate;

    @Transactional
    public List<ChatReactionSummaryDto> toggleReaction(Long roomId, Long messageId, String emoji, Long memberId) {
        String normalizedEmoji = emoji != null ? emoji.trim() : "";
        if (!ALLOWED_EMOJI_SET.contains(normalizedEmoji)) {
            throw new MyException(MyErrorCode.INVALID_INPUT);
        }

        ChatRoom chatRoom = chatRoomRepository.findById(roomId)
                .orElseThrow(() -> new MyException(MyErrorCode.NOT_FOUND_CHATROOM));
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new MyException(MyErrorCode.USER_NOT_FOUND));

        ChatRoomMember membership = chatRoomMemberRepository.findByChatRoomAndMember(chatRoom, member)
                .orElseThrow(() -> new MyException(MyErrorCode.NOT_CHATROOM_MEMBER));
        if (membership.getStatus() != ChatMemberStatus.JOINED) {
            throw new MyException(MyErrorCode.NOT_CHATROOM_MEMBER);
        }

        ChatMessage message = chatMessageRepository.findById(messageId)
                .orElseThrow(() -> new MyException(MyErrorCode.INVALID_INPUT));
        if (!message.getChatRoom().getId().equals(roomId)) {
            throw new MyException(MyErrorCode.INVALID_INPUT);
        }

        // 안 B: 1인당 메시지 1개에 여러 이모지 중복 선택 허용 — 같은 이모지만 토글
        Optional<ChatMessageReaction> existingOpt = reactionRepository
                .findByChatMessageIdAndMemberIdAndEmoji(messageId, memberId, normalizedEmoji);
        if (existingOpt.isPresent()) {
            reactionRepository.delete(existingOpt.get());
        } else {
            reactionRepository.save(ChatMessageReaction.builder()
                    .chatMessageId(messageId)
                    .memberId(memberId)
                    .emoji(normalizedEmoji)
                    .build());
        }

        List<ChatMessageReaction> updatedRows = reactionRepository.findAllByChatMessageId(messageId);
        List<ChatReactionSummaryDto> summary = summarize(updatedRows, memberId);
        messagingTemplate.convertAndSend("/sub/room/" + roomId + "/read", "updated");
        return summary;
    }

    @Transactional(readOnly = true)
    public List<ChatMessageReactionDetailDto> getReactionDetails(Long roomId, Long messageId, Long viewerMemberId) {
        ChatRoom chatRoom = chatRoomRepository.findById(roomId)
                .orElseThrow(() -> new MyException(MyErrorCode.NOT_FOUND_CHATROOM));
        Member viewer = memberRepository.findById(viewerMemberId)
                .orElseThrow(() -> new MyException(MyErrorCode.USER_NOT_FOUND));

        ChatRoomMember viewerMembership = chatRoomMemberRepository.findByChatRoomAndMember(chatRoom, viewer)
                .orElseThrow(() -> new MyException(MyErrorCode.NOT_CHATROOM_MEMBER));
        if (viewerMembership.getStatus() != ChatMemberStatus.JOINED) {
            throw new MyException(MyErrorCode.NOT_CHATROOM_MEMBER);
        }

        ChatMessage message = chatMessageRepository.findById(messageId)
                .orElseThrow(() -> new MyException(MyErrorCode.INVALID_INPUT));
        if (!message.getChatRoom().getId().equals(roomId)) {
            throw new MyException(MyErrorCode.INVALID_INPUT);
        }

        List<ChatMessageReaction> rows = reactionRepository.findAllByChatMessageId(messageId);
        if (rows.isEmpty()) {
            return Collections.emptyList();
        }

        List<ChatMessageReaction> sortedRows = new ArrayList<>(rows);
        sortedRows.sort(Comparator
                .comparingInt((ChatMessageReaction r) -> {
                    int idx = ALLOWED_EMOJIS.indexOf(r.getEmoji());
                    return idx >= 0 ? idx : Integer.MAX_VALUE;
                })
                .thenComparing(ChatMessageReaction::getCreateDate, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(ChatMessageReaction::getId, Comparator.nullsLast(Comparator.naturalOrder())));

        Set<Long> memberIds = sortedRows.stream()
                .map(ChatMessageReaction::getMemberId)
                .collect(Collectors.toSet());

        Map<Long, Member> memberMap = memberRepository.findAllById(memberIds).stream()
                .collect(Collectors.toMap(Member::getId, Function.identity()));
        Map<Long, ChatRoomMember> membershipMap = chatRoomMemberRepository
                .findAllByChatRoomAndMemberIdIn(chatRoom, memberIds).stream()
                .collect(Collectors.toMap(cm -> cm.getMember().getId(), Function.identity(), (a, b) -> a));

        ChatIdentityMode identityMode = chatRoom.getResolvedIdentityMode();
        boolean isAnonymous = identityMode == ChatIdentityMode.ANONYMOUS;

        List<ChatMessageReactionDetailDto> details = new ArrayList<>(sortedRows.size());
        for (ChatMessageReaction row : sortedRows) {
            Long targetMemberId = row.getMemberId();
            Member member = memberMap.get(targetMemberId);
            ChatRoomMember membership = membershipMap.get(targetMemberId);

            String displayName;
            Long fireId;
            if (member == null) {
                displayName = "(알 수 없음)";
                fireId = null;
            } else {
                boolean isOfficialPersonalAdmin = chatRoom.isOfficial()
                        && chatRoom.getType() == ChatRoomType.PERSONAL
                        && member.getRoles() != null
                        && member.getRoles().contains("ROLE_ADMIN");
                displayName = resolveDisplayName(chatRoom, identityMode, member, membership);
                fireId = (isAnonymous || isOfficialPersonalAdmin) ? null : member.getFireId();
            }

            details.add(ChatMessageReactionDetailDto.builder()
                    .emoji(row.getEmoji())
                    .chatRoomMemberId(membership != null ? membership.getId() : null)
                    .displayName(displayName)
                    .fireId(fireId)
                    .isMe(viewerMemberId.equals(targetMemberId))
                    .reactedAt(row.getCreateDate())
                    .build());
        }
        return details;
    }

    private String resolveDisplayName(ChatRoom chatRoom, ChatIdentityMode mode, Member member, ChatRoomMember membership) {
        if (chatRoom.isOfficial()
                && chatRoom.getType() == ChatRoomType.PERSONAL
                && member.getRoles() != null
                && member.getRoles().contains("ROLE_ADMIN")) {
            return chatRedisService.getOrAssignAdminNickname(chatRoom.getId(), member.getId());
        }
        return switch (mode) {
            case ANONYMOUS -> {
                if (membership != null && membership.getAnonymousNickname() != null
                        && !membership.getAnonymousNickname().isBlank()) {
                    yield membership.getAnonymousNickname();
                }
                yield chatRedisService.getOrAssignAnonymousNickname(chatRoom.getId(), member.getId());
            }
            case REAL_NAME -> member.getDisplayName();
            case NICKNAME -> member.getNickname();
        };
    }

    @Transactional(readOnly = true)
    public Map<Long, List<ChatReactionSummaryDto>> buildReactionSummaryMap(Collection<Long> messageIds, Long viewerMemberId) {
        if (messageIds == null || messageIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<ChatMessageReaction> rows = reactionRepository.findAllByChatMessageIdIn(messageIds);
        if (rows.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, List<ChatMessageReaction>> groupedByMsg = new HashMap<>();
        for (ChatMessageReaction row : rows) {
            groupedByMsg.computeIfAbsent(row.getChatMessageId(), k -> new ArrayList<>()).add(row);
        }
        Map<Long, List<ChatReactionSummaryDto>> result = new HashMap<>();
        groupedByMsg.forEach((msgId, msgRows) -> result.put(msgId, summarize(msgRows, viewerMemberId)));
        return result;
    }

    private List<ChatReactionSummaryDto> summarize(List<ChatMessageReaction> rows, Long viewerMemberId) {
        if (rows == null || rows.isEmpty()) {
            return Collections.emptyList();
        }
        Map<String, Long> countMap = new HashMap<>();
        Set<String> reactedByMeSet = new HashSet<>();
        for (ChatMessageReaction row : rows) {
            countMap.merge(row.getEmoji(), 1L, Long::sum);
            if (viewerMemberId != null && viewerMemberId.equals(row.getMemberId())) {
                reactedByMeSet.add(row.getEmoji());
            }
        }
        List<ChatReactionSummaryDto> list = new ArrayList<>();
        for (String allowed : ALLOWED_EMOJIS) {
            Long count = countMap.get(allowed);
            if (count != null && count > 0) {
                list.add(ChatReactionSummaryDto.builder()
                        .emoji(allowed)
                        .count(count)
                        .reactedByMe(reactedByMeSet.contains(allowed))
                        .build());
            }
        }
        return list;
    }
}
