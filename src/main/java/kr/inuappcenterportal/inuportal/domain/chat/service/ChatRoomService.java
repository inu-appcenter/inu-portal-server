package kr.inuappcenterportal.inuportal.domain.chat.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatMessage;
import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatRoom;
import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatRoomMember;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatIdentityMode;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatMemberStatus;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatNotificationMode;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatRoomStatus;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatRoomType;
import kr.inuappcenterportal.inuportal.domain.chat.enums.MessageType;
import kr.inuappcenterportal.inuportal.domain.chat.dto.*;
import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatRoomAutoJoinRule;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatMessageRepository;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatRoomAutoJoinRuleRepository;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatRoomMemberRepository;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatRoomRepository;
import kr.inuappcenterportal.inuportal.domain.member.dto.MemberProfileResponseDto;
import kr.inuappcenterportal.inuportal.domain.member.enums.FriendStatus;
import kr.inuappcenterportal.inuportal.domain.member.model.Member;
import kr.inuappcenterportal.inuportal.domain.member.model.Friend;
import kr.inuappcenterportal.inuportal.domain.member.repository.BlockRepository;
import kr.inuappcenterportal.inuportal.domain.member.repository.FriendRepository;
import kr.inuappcenterportal.inuportal.domain.member.repository.MemberRepository;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyErrorCode;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyException;
import kr.inuappcenterportal.inuportal.domain.firebase.dto.ChatPushPayload;
import kr.inuappcenterportal.inuportal.domain.firebase.service.FcmAsyncService;
import kr.inuappcenterportal.inuportal.domain.image.service.ImageService;
import io.hypersistence.tsid.TSID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.messaging.simp.SimpMessageSendingOperations;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.DigestUtils;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class ChatRoomService {

    private static final int MAX_EXTRA_DATA_LENGTH = 2000;
    private static final String HMAC_ALGORITHM = "HmacSHA256";

    private final ChatRoomRepository chatRoomRepository;
    private final ChatRoomMemberRepository chatRoomMemberRepository;
    private final ChatMessageRepository chatMessageRepository;
    private final MemberRepository memberRepository;
    private final BlockRepository blockRepository;
    private final ChatRedisService chatRedisService;
    private final ImageService imageService;
    private final FriendRepository friendRepository;
    private final FcmAsyncService fcmAsyncService;
    private final SimpMessageSendingOperations messagingTemplate;
    private final ObjectMapper objectMapper;
    private final InuChatAiService inuChatAiService;

    @Autowired(required = false)
    private ChatRoomAutoJoinRuleRepository chatRoomAutoJoinRuleRepository;

    @Autowired(required = false)
    private ChatMessageReactionService chatMessageReactionService;

    private static final int MAX_REPLY_CONTENT_LENGTH = 100;

    @Value("${jwtSecret}")
    private String salt;

    @Value("${chatImagePath}")
    private String chatImagePath;

    @Value("${imagePath}")
    private String imagePath;

    public String getSenderHash(Long roomId, Long memberId) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(salt.getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM));
            byte[] digest = mac.doFinal((roomId + ":" + memberId).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            throw new IllegalStateException("발신자 해시 생성에 실패했습니다.", e);
        }
    }

    private ChatRoomMember requireJoinedMember(ChatRoom chatRoom, Member member) {
        ChatRoomMember chatRoomMember = chatRoomMemberRepository.findByChatRoomAndMember(chatRoom, member)
                .orElseThrow(() -> new MyException(MyErrorCode.NOT_CHATROOM_MEMBER));
        if (chatRoomMember.getStatus() != ChatMemberStatus.JOINED) {
            throw new MyException(MyErrorCode.NOT_CHATROOM_MEMBER);
        }
        return chatRoomMember;
    }

    private ChatReplyPreviewDto resolveReplyPreview(ChatRoom chatRoom, Long replyToMessageId) {
        if (replyToMessageId == null) {
            return null;
        }
        Optional<ChatMessage> targetOpt = chatMessageRepository.findById(replyToMessageId);
        if (targetOpt.isEmpty() || !targetOpt.get().getChatRoom().getId().equals(chatRoom.getId())) {
            return null;
        }
        ChatMessage target = targetOpt.get();
        String raw = target.getContent() != null ? target.getContent().trim() : "";
        String preview;
        if (raw.isEmpty() && target.getImageCount() > 0) {
            preview = "사진";
        } else if (raw.length() > MAX_REPLY_CONTENT_LENGTH) {
            preview = raw.substring(0, MAX_REPLY_CONTENT_LENGTH);
        } else {
            preview = raw;
        }
        return ChatReplyPreviewDto.builder()
                .messageId(target.getId())
                .senderNickname(target.getSenderNickname())
                .content(preview)
                .build();
    }

    public String resolveDisplayNameForMember(ChatRoom chatRoom, Member member, ChatRoomMember membership) {
        return resolveDisplayName(chatRoom, member, membership);
    }

    private void saveChatMessageImmediately(ChatRoom chatRoom, Member sender, Long messageId,
                                            String content, String senderNickname, int imageCount,
                                            MessageType messageType, String extraData, LocalDateTime now) {
        saveChatMessageImmediately(chatRoom, sender, messageId, content, senderNickname, imageCount,
                messageType, extraData, null, now);
    }

    private void saveChatMessageImmediately(ChatRoom chatRoom, Member sender, Long messageId,
                                            String content, String senderNickname, int imageCount,
                                            MessageType messageType, String extraData,
                                            ChatReplyPreviewDto replyTo, LocalDateTime now) {
        boolean extraDataTooLong = extraData != null && extraData.length() > MAX_EXTRA_DATA_LENGTH;
        MessageType resolvedType = extraDataTooLong ? MessageType.TEXT
                : (messageType != null ? messageType : MessageType.TEXT);
        String resolvedExtraData = extraDataTooLong ? null : extraData;

        ChatMessage chatMessage = ChatMessage.builder()
                .id(messageId)
                .chatRoom(chatRoom)
                .sender(sender)
                .content(content)
                .senderNickname(senderNickname)
                .imageCount(imageCount)
                .messageType(resolvedType)
                .extraData(resolvedExtraData)
                .replyToMessageId(replyTo != null ? replyTo.getMessageId() : null)
                .replyToSenderNickname(replyTo != null ? replyTo.getSenderNickname() : null)
                .replyToContent(replyTo != null ? replyTo.getContent() : null)
                .createDate(now)
                .modifiedDate(now)
                .build();
        chatMessageRepository.saveAndFlush(chatMessage);
    }

    private List<Long> getSortedLastReadMessageIds(ChatRoom chatRoom) {
        return chatRoomMemberRepository
                .findSortedLastReadMessageIdsByChatRoomAndStatus(chatRoom, ChatMemberStatus.JOINED)
                .stream()
                .map(id -> id == null ? 0L : id)
                .toList();
    }

    private Map<Long, String> buildMyFriendAliasMap(Member member) {
        Map<Long, String> friendAliasMap = new HashMap<>();
        List<Friend> sent = friendRepository.findAllByRequesterAndStatus(member, FriendStatus.ACCEPTED);
        sent.forEach(f -> {
            if (f.getRequesterAlias() != null && !f.getRequesterAlias().isBlank()) {
                friendAliasMap.put(f.getReceiver().getId(), f.getRequesterAlias());
            }
        });
        List<Friend> received = friendRepository.findAllByReceiverAndStatus(member, FriendStatus.ACCEPTED);
        received.forEach(f -> {
            if (f.getReceiverAlias() != null && !f.getReceiverAlias().isBlank()) {
                friendAliasMap.put(f.getRequester().getId(), f.getReceiverAlias());
            }
        });
        return friendAliasMap;
    }

    private String resolveAnonymousNickname(ChatRoom chatRoom, ChatRoomMember membership, Long memberId) {
        if (membership != null && membership.getAnonymousNickname() != null && !membership.getAnonymousNickname().isBlank()) {
            String persisted = membership.getAnonymousNickname();
            chatRedisService.cacheAnonymousNickname(chatRoom.getId(), memberId, persisted);
            return persisted;
        }
        String assigned = chatRedisService.getOrAssignAnonymousNickname(chatRoom.getId(), memberId);
        if (membership != null) {
            membership.assignAnonymousNickname(assigned);
        }
        return assigned;
    }

    private boolean isAdminMember(Member member) {
        return member != null && member.getRoles() != null && member.getRoles().contains("ROLE_ADMIN");
    }

    private boolean isOfficialPersonalAdmin(ChatRoom chatRoom, Member member) {
        return chatRoom.isOfficial()
                && chatRoom.getType() == ChatRoomType.PERSONAL
                && isAdminMember(member);
    }

    private String resolveDisplayName(ChatRoom chatRoom, Member member, ChatRoomMember membership) {
        if (isOfficialPersonalAdmin(chatRoom, member)) {
            return chatRedisService.getOrAssignAdminNickname(chatRoom.getId(), member.getId());
        }
        ChatIdentityMode mode = chatRoom.getResolvedIdentityMode();
        return switch (mode) {
            case ANONYMOUS -> resolveAnonymousNickname(chatRoom, membership, member.getId());
            case REAL_NAME -> member.getDisplayName();
            case NICKNAME -> member.getNickname();
        };
    }

    @Transactional
    public void sendMessage(ChatMessageRequestDto messageDto, Long memberId) {
        Member sender = memberRepository.findById(memberId)
                .orElseThrow(() -> new MyException(MyErrorCode.USER_NOT_FOUND));

        ChatRoom chatRoom = chatRoomRepository.findById(messageDto.getRoomId())
                .orElseThrow(() -> new MyException(MyErrorCode.NOT_FOUND_CHATROOM));

        if (chatRoom.getStatus() == ChatRoomStatus.CLOSED) {
            throw new MyException(MyErrorCode.CHATROOM_CLOSED);
        }

        ChatRoomMember senderChatRoomMember = requireJoinedMember(chatRoom, sender);

        String nickname = resolveDisplayName(chatRoom, sender, senderChatRoomMember);

        LocalDateTime now = LocalDateTime.now();
        String senderHash = getSenderHash(chatRoom.getId(), memberId);
        Long messageId = TSID.fast().toLong();

        Set<String> activeUserIds = chatRedisService.getRoomUserIds(messageDto.getRoomId());
        int totalJoined = chatRoomMemberRepository.countByChatRoomAndStatus(chatRoom, ChatMemberStatus.JOINED);
        int initialUnreadCount = Math.max(0, totalJoined - activeUserIds.size());

        MessageType messageType = messageDto.getMessageType() != null ? messageDto.getMessageType() : MessageType.TEXT;
        String extraData = messageDto.getExtraData();
        // 챗불이 답변·시간 맞추기 카드는 서버만 만든다. 사용자가 그 종류로 보내면 일반 메시지로 낮춰
        // 다른 사람이 만든 카드나 챗불이 답변인 척하는 메시지가 남지 않게 한다.
        if (messageType.isServerOnly()) {
            log.warn("서버 전용 메시지 종류로 전송 시도 memberId:{}, roomId:{}, messageType:{}",
                    memberId, messageDto.getRoomId(), messageType);
            messageType = MessageType.TEXT;
            extraData = null;
        }
        boolean isBotQuestion = messageType == MessageType.BOT_QUESTION
                || (messageDto.getContent() != null && messageDto.getContent().contains("[CHATBULI_QUESTION]"));
        if (isBotQuestion) {
            messageType = MessageType.BOT_QUESTION;
        }

        ChatReplyPreviewDto replyTo = resolveReplyPreview(chatRoom, messageDto.getReplyToMessageId());

        saveChatMessageImmediately(chatRoom, sender, messageId, messageDto.getContent(), nickname,
                messageDto.getImageCount(), messageType, extraData, replyTo, now);

        ChatMessageResponseDto responseDto = ChatMessageResponseDto.builder()
                .messageId(messageId)
                .roomId(messageDto.getRoomId())
                .senderNickname(nickname)
                .senderHash(senderHash)
                .senderChatRoomMemberId(senderChatRoomMember.getId())
                .content(messageDto.getContent())
                .imageCount(messageDto.getImageCount())
                .messageType(messageType)
                .extraData(extraData)
                .replyTo(replyTo)
                .unreadCount(initialUnreadCount)
                .createDate(now)
                .build();

        broadcastAndCache(messageDto.getRoomId(), responseDto);

        // 현재 방에 있는 사람들의 읽음 상태를 DB에 일괄 업데이트
        List<Long> activeMemberIds = activeUserIds.stream().map(Long::parseLong).toList();
        if (!activeMemberIds.isEmpty()) {
            chatRoomMemberRepository.updateLastReadMessageIdByRoomAndMemberIds(chatRoom, activeMemberIds, messageId);
        }

        sendChatNotification(chatRoom, sender, nickname, messageDto.getContent());

        if (isBotQuestion) {
            processBotQuestionAsync(chatRoom, sender, memberId, messageDto.getContent());
        }
    }

    private void processBotQuestionAsync(ChatRoom chatRoom, Member sender, Long memberId, String rawContent) {
        String cleanQuestion = extractCleanQuestion(rawContent);
        inuChatAiService.requestChat(memberId, cleanQuestion, List.of())
                .subscribe(aiAnswer -> {
                    try {
                        sendBotAnswer(chatRoom.getId(), sender, aiAnswer);
                    } catch (Exception e) {
                        log.error("챗불이 답변 브로드캐스트 실패: roomId={}, error={}", chatRoom.getId(), e.getMessage(), e);
                    }
                });
    }

    // 다른 기능이 서버에서 채팅 메시지를 보낼 때 쓴다(예: 시간 맞추기 카드·알림).
    // 호출하는 쪽이 메시지 번호를 미리 정해 자기 기록에 남길 수 있도록 messageId를 받는다.
    // 실시간 전송·캐시·DB 저장 대기열·채팅 푸시는 sendMessage와 같다. 호출하는 쪽 트랜잭션이 커밋된 뒤에 호출한다.
    @Transactional
    public void sendServerMessage(Long messageId, Long roomId, Long senderId, String content,
                                  MessageType messageType, String extraData) {
        Member sender = memberRepository.findById(senderId)
                .orElseThrow(() -> new MyException(MyErrorCode.USER_NOT_FOUND));
        ChatRoom chatRoom = chatRoomRepository.findById(roomId)
                .orElseThrow(() -> new MyException(MyErrorCode.NOT_FOUND_CHATROOM));

        if (chatRoom.getStatus() == ChatRoomStatus.CLOSED) {
            throw new MyException(MyErrorCode.CHATROOM_CLOSED);
        }

        ChatRoomMember senderChatRoomMember = requireJoinedMember(chatRoom, sender);

        String nickname = resolveDisplayName(chatRoom, sender, senderChatRoomMember);

        LocalDateTime now = LocalDateTime.now();
        Set<String> activeUserIds = chatRedisService.getRoomUserIds(roomId);
        int totalJoined = chatRoomMemberRepository.countByChatRoomAndStatus(chatRoom, ChatMemberStatus.JOINED);
        int initialUnreadCount = Math.max(0, totalJoined - activeUserIds.size());

        saveChatMessageImmediately(chatRoom, sender, messageId, content, nickname, 0, messageType, extraData, now);

        ChatMessageResponseDto responseDto = ChatMessageResponseDto.builder()
                .messageId(messageId)
                .roomId(roomId)
                .senderNickname(nickname)
                .senderHash(getSenderHash(roomId, senderId))
                .senderChatRoomMemberId(senderChatRoomMember.getId())
                .content(content)
                .imageCount(0)
                .messageType(messageType)
                .extraData(extraData)
                .unreadCount(initialUnreadCount)
                .createDate(now)
                .build();

        broadcastAndCache(roomId, responseDto);

        List<Long> activeMemberIds = activeUserIds.stream().map(Long::parseLong).toList();
        if (!activeMemberIds.isEmpty()) {
            chatRoomMemberRepository.updateLastReadMessageIdByRoomAndMemberIds(chatRoom, activeMemberIds, messageId);
        }

        sendChatNotification(chatRoom, sender, nickname, content);
    }

    @Transactional
    public void sendBotAnswer(Long roomId, Member triggerUser, String aiAnswer) {
        ChatRoom chatRoom = chatRoomRepository.findById(roomId).orElse(null);
        if (chatRoom == null) return;

        LocalDateTime now = LocalDateTime.now();
        Long messageId = TSID.fast().toLong();

        Set<String> activeUserIds = chatRedisService.getRoomUserIds(roomId);
        int totalJoined = chatRoomMemberRepository.countByChatRoomAndStatus(chatRoom, ChatMemberStatus.JOINED);
        int initialUnreadCount = Math.max(0, totalJoined - activeUserIds.size());

        String answerContent = aiAnswer != null ? aiAnswer : "";
        if (answerContent.length() > 4000) {
            answerContent = answerContent.substring(0, 3995) + "...";
        }

        saveChatMessageImmediately(chatRoom, triggerUser, messageId, answerContent, "챗불이",
                0, MessageType.BOT_ANSWER, null, now);

        ChatMessageResponseDto botResponseDto = ChatMessageResponseDto.builder()
                .messageId(messageId)
                .roomId(roomId)
                .senderNickname("챗불이")
                .senderHash("BOT_CHATBULI")
                .senderChatRoomMemberId(null)
                .content(answerContent)
                .imageCount(0)
                .messageType(MessageType.BOT_ANSWER)
                .unreadCount(initialUnreadCount)
                .createDate(now)
                .build();

        broadcastAndCache(roomId, botResponseDto);

        List<Long> activeMemberIds = activeUserIds.stream().map(Long::parseLong).toList();
        if (!activeMemberIds.isEmpty()) {
            chatRoomMemberRepository.updateLastReadMessageIdByRoomAndMemberIds(chatRoom, activeMemberIds, messageId);
        }

        String pushPreview = aiAnswer != null && aiAnswer.length() > 60 ? aiAnswer.substring(0, 60) + "..." : aiAnswer;
        sendChatNotification(chatRoom, triggerUser, "챗불이", pushPreview != null && !pushPreview.isBlank() ? pushPreview : "챗불이 답변이 도착했습니다.");
    }

    private String extractCleanQuestion(String rawContent) {
        if (rawContent == null) return "";
        String clean = rawContent.trim();
        if (clean.startsWith("[챗불이에게 질문]")) {
            clean = clean.substring("[챗불이에게 질문]".length()).trim();
        }
        if (clean.endsWith("[CHATBULI_QUESTION]")) {
            clean = clean.substring(0, clean.length() - "[CHATBULI_QUESTION]".length()).trim();
        }
        return clean;
    }

    @Transactional
    public ChatMessageResponseDto sendMessageWithImages(ChatMessageRequestDto messageDto, List<MultipartFile> images,
            Long memberId) throws IOException {
        Member sender = memberRepository.findById(memberId)
                .orElseThrow(() -> new MyException(MyErrorCode.USER_NOT_FOUND));

        ChatRoom chatRoom = chatRoomRepository.findById(messageDto.getRoomId())
                .orElseThrow(() -> new MyException(MyErrorCode.NOT_FOUND_CHATROOM));

        if (chatRoom.getStatus() == ChatRoomStatus.CLOSED) {
            throw new MyException(MyErrorCode.CHATROOM_CLOSED);
        }

        ChatRoomMember senderChatRoomMember = requireJoinedMember(chatRoom, sender);

        String nickname = resolveDisplayName(chatRoom, sender, senderChatRoomMember);

        Long messageId = TSID.fast().toLong();
        LocalDateTime now = LocalDateTime.now();

        ChatReplyPreviewDto replyTo = resolveReplyPreview(chatRoom, messageDto.getReplyToMessageId());

        saveChatMessageImmediately(chatRoom, sender, messageId, messageDto.getContent(), nickname,
                images.size(), MessageType.TEXT, null, replyTo, now);

        imageService.saveChatImage(chatRoom.getId(), messageId, images, chatImagePath);

        Set<String> activeUserIds = chatRedisService.getRoomUserIds(chatRoom.getId());
        int totalJoined = chatRoomMemberRepository.countByChatRoomAndStatus(chatRoom, ChatMemberStatus.JOINED);
        int initialUnreadCount = Math.max(0, totalJoined - activeUserIds.size());

        String senderHash = getSenderHash(chatRoom.getId(), memberId);
        ChatMessageResponseDto responseDto = ChatMessageResponseDto.builder()
                .messageId(messageId)
                .roomId(chatRoom.getId())
                .senderNickname(nickname)
                .senderHash(senderHash)
                .senderChatRoomMemberId(senderChatRoomMember.getId())
                .content(messageDto.getContent())
                .imageCount(images.size())
                .replyTo(replyTo)
                .unreadCount(initialUnreadCount)
                .createDate(now)
                .build();

        broadcastAndCache(chatRoom.getId(), responseDto);

        // 현재 방에 있는 사람들의 읽음 상태를 DB에 일괄 업데이트
        List<Long> activeMemberIds = activeUserIds.stream().map(Long::parseLong).toList();
        if (!activeMemberIds.isEmpty()) {
            chatRoomMemberRepository.updateLastReadMessageIdByRoomAndMemberIds(chatRoom, activeMemberIds, messageId);
        }

        sendChatNotification(chatRoom, sender, nickname, images.isEmpty() ? messageDto.getContent() : "사진을 보냈습니다.");

        return responseDto;
    }

    private void broadcastAndCache(Long roomId, ChatMessageResponseDto responseDto) {
        messagingTemplate.convertAndSend("/sub/room/" + roomId, responseDto);

        try {
            String messageJson = objectMapper.writeValueAsString(responseDto);
            chatRedisService.saveMessageToCache(roomId, messageJson);
        } catch (JsonProcessingException e) {
            log.error("메시지 캐싱 중 직렬화 오류 발생: {}", responseDto, e);
        }
    }

    public void broadcastReadUpdate(Long roomId) {
        messagingTemplate.convertAndSend("/sub/room/" + roomId + "/read", "updated");
    }

    private static final String SYSTEM_SENDER_NICKNAME = "알림";
    private static final String OFFICIAL_ADMIN_NICKNAME = "INTIP 운영자";
    private static final String OFFICIAL_ADMIN_SENDER_HASH = "OFFICIAL_ADMIN";

    @Transactional
    public ChatMessageResponseDto sendOfficialAdminMessage(Long roomId, String content, boolean pinAsNotice, Long adminId) {
        Member admin = memberRepository.findById(adminId)
                .orElseThrow(() -> new MyException(MyErrorCode.USER_NOT_FOUND));
        if (!isAdminMember(admin)) {
            throw new MyException(MyErrorCode.NOT_ADMIN);
        }

        ChatRoom chatRoom = chatRoomRepository.findById(roomId)
                .orElseThrow(() -> new MyException(MyErrorCode.NOT_FOUND_CHATROOM));
        if (chatRoom.getType() != ChatRoomType.OPEN || !chatRoom.isOfficial()) {
            throw new MyException(MyErrorCode.HAS_NOT_POST_AUTHORIZATION);
        }
        if (chatRoom.getStatus() == ChatRoomStatus.CLOSED) {
            throw new MyException(MyErrorCode.CHATROOM_CLOSED);
        }

        String trimmed = content == null ? "" : content.trim();
        if (trimmed.isEmpty()) {
            throw new MyException(MyErrorCode.INVALID_INPUT);
        }

        Long messageId = TSID.fast().toLong();
        LocalDateTime now = LocalDateTime.now();
        Set<String> activeUserIds = chatRedisService.getRoomUserIds(roomId);
        int totalJoined = chatRoomMemberRepository.countByChatRoomAndStatus(chatRoom, ChatMemberStatus.JOINED);
        int initialUnreadCount = Math.max(0, totalJoined - activeUserIds.size());

        ChatMessage chatMessage = ChatMessage.builder()
                .id(messageId)
                .chatRoom(chatRoom)
                .sender(admin)
                .content(trimmed)
                .senderNickname(OFFICIAL_ADMIN_NICKNAME)
                .imageCount(0)
                .messageType(MessageType.TEXT)
                .createDate(now)
                .modifiedDate(now)
                .build();
        chatMessageRepository.save(chatMessage);

        ChatMessageResponseDto dto = ChatMessageResponseDto.builder()
                .messageId(messageId)
                .roomId(roomId)
                .senderNickname(OFFICIAL_ADMIN_NICKNAME)
                .senderHash(OFFICIAL_ADMIN_SENDER_HASH)
                .senderChatRoomMemberId(null)
                .content(trimmed)
                .imageCount(0)
                .unreadCount(initialUnreadCount)
                .messageType(MessageType.TEXT)
                .createDate(now)
                .build();

        broadcastAndCache(roomId, dto);

        if (pinAsNotice) {
            chatRoom.pinNotice(messageId, trimmed, OFFICIAL_ADMIN_NICKNAME, now);
            broadcastReadUpdate(roomId);
        }

        sendChatNotification(chatRoom, admin, OFFICIAL_ADMIN_NICKNAME, trimmed);
        return dto;
    }

    public void saveAndBroadcastSystemMessage(ChatRoom chatRoom, Member actor, Long actorChatRoomMemberId, String content) {
        Long messageId = TSID.fast().toLong();
        LocalDateTime now = LocalDateTime.now();

        ChatMessage chatMessage = ChatMessage.builder()
                .id(messageId)
                .chatRoom(chatRoom)
                .sender(actor)
                .content(content)
                .senderNickname(SYSTEM_SENDER_NICKNAME)
                .imageCount(0)
                .messageType(MessageType.TEXT)
                .createDate(now)
                .modifiedDate(now)
                .build();
        chatMessageRepository.save(chatMessage);

        ChatMessageResponseDto systemMessageDto = ChatMessageResponseDto.builder()
                .messageId(messageId)
                .roomId(chatRoom.getId())
                .senderNickname(SYSTEM_SENDER_NICKNAME)
                .senderHash(getSenderHash(chatRoom.getId(), actor.getId()))
                .senderChatRoomMemberId(actorChatRoomMemberId)
                .content(content)
                .imageCount(0)
                .messageType(MessageType.TEXT)
                .unreadCount(0)
                .createDate(now)
                .build();

        broadcastAndCache(chatRoom.getId(), systemMessageDto);
    }

    @Transactional(readOnly = true)
    public UnreadTotalCountResponseDto getTotalUnreadCount(Long memberId) {
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new MyException(MyErrorCode.USER_NOT_FOUND));

        List<ChatRoomMember> joinedRooms = chatRoomMemberRepository.findAllByMemberAndStatus(member,
                ChatMemberStatus.JOINED);
        long totalUnread = 0;

        for (ChatRoomMember m : joinedRooms) {
            if (m.getChatRoom().getStatus() != ChatRoomStatus.ACTIVE) {
                continue;
            }
            totalUnread += chatMessageRepository.countByChatRoomAndIdGreaterThanAndSenderNicknameNot(
                    m.getChatRoom(),
                    m.getLastReadMessageId() == null ? 0L : m.getLastReadMessageId(),
                    SYSTEM_SENDER_NICKNAME);
        }

        return new UnreadTotalCountResponseDto(totalUnread);
    }

    @Transactional(readOnly = true)
    public List<MyChatRoomResponseDto> getMyChatRooms(Long memberId) {
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new MyException(MyErrorCode.USER_NOT_FOUND));

        List<ChatRoomMember> joinedRooms = chatRoomMemberRepository.findAllByMemberAndStatus(member,
                ChatMemberStatus.JOINED);
        List<Long> blockedMemberIds = blockRepository.findAllByBlocker(member).stream()
                .map(b -> b.getBlocked().getId()).collect(Collectors.toList());
        Map<Long, String> friendAliasMap = buildMyFriendAliasMap(member);

        return joinedRooms.stream()
                .filter(m -> m.getChatRoom().getStatus() == ChatRoomStatus.ACTIVE)
                .map(m -> {
                    ChatRoom room = m.getChatRoom();

                    Optional<ChatMessage> lastMsgOpt = chatMessageRepository
                            .findTop50ByChatRoomOrderByCreateDateDesc(room)
                            .stream()
                            .filter(msg -> !blockedMemberIds.contains(msg.getSender().getId()))
                            .findFirst();

                    long unreadCount = chatMessageRepository.countByChatRoomAndIdGreaterThanAndSenderNicknameNot(
                            room,
                            m.getLastReadMessageId() == null ? 0L : m.getLastReadMessageId(),
                            SYSTEM_SENDER_NICKNAME);
                    boolean pushEnabled = m.getPushEnabled() != null ? m.getPushEnabled() : true;

                    String title = room.getTitle();
                    String senderName = "";
                    Long senderProfileImageNumber = null;
                    LocalDateTime lastMessageTime = room.getCreateDate();
                    String lastMessageContent = "아직 대화가 없습니다.";
                    String friendAlias = null;

                    List<Long> participantProfileImageNumbers = new ArrayList<>();
                    // 개인 채팅방 처리
                    if (room.getType() == ChatRoomType.PERSONAL) {
                        if (room.isOfficial() && !member.getRoles().contains("ROLE_ADMIN")) {
                            title = "INTIP 운영자";
                        } else {
                            List<ChatRoomMember> roomMembers = chatRoomMemberRepository.findAllByChatRoomAndStatus(room,
                                    ChatMemberStatus.JOINED);
                            
                            // 참여자들 중 본인을 제외한 멤버들의 프로필 이미지 번호 추출 (최대 4개)
                            participantProfileImageNumbers = roomMembers.stream()
                                    .filter(orm -> !orm.getMember().getId().equals(memberId))
                                    .map(orm -> orm.getMember().getFireId())
                                    .limit(4)
                                    .collect(Collectors.toList());

                            // 1:1 채팅방(참여 인원 2명)인 경우 항상 상대방 정보 사용
                            if (roomMembers.size() == 2) {
                                Optional<ChatRoomMember> otherMemberOpt = roomMembers.stream()
                                        .filter(orm -> !orm.getMember().getId().equals(memberId)).findFirst();
                                if (otherMemberOpt.isPresent()) {
                                    ChatRoomMember otherRoomMember = otherMemberOpt.get();
                                    Member otherMember = otherRoomMember.getMember();
                                    title = resolveDisplayName(room, otherMember, otherRoomMember);
                                    if (!room.getResolvedIdentityMode().isAnonymous()) {
                                        friendAlias = friendAliasMap.get(otherMember.getId());
                                        senderProfileImageNumber = otherMember.getFireId(); // 상대방 프로필 번호로 고정
                                    } else {
                                        senderProfileImageNumber = null;
                                    }
                                } else {
                                    title = "알 수 없음";
                                }
                            }
                            // 3인 이상 단체 개인방인 경우 프로필 번호를 null로 설정
                            else if (roomMembers.size() >= 3) {
                                senderProfileImageNumber = null;
                            }
                            
                            // 본인의 커스텀 방 제목이 있으면 최우선 적용
                            if (m.getCustomTitle() != null && !m.getCustomTitle().trim().isEmpty()) {
                                title = m.getCustomTitle().trim();
                            } else if (roomMembers.size() > 2) {
                                // 커스텀 제목이 없는 단체방의 경우 상대방 표시 이름들 노출
                                title = roomMembers.stream()
                                        .filter(orm -> !orm.getMember().getId().equals(memberId))
                                        .map(crm -> resolveDisplayName(room, crm.getMember(), crm))
                                        .collect(Collectors.joining(", "));
                            }
                        }
                    } else {
                        // 오픈채팅방의 경우에도 개인이 커스텀 방 제목을 설정했으면 우선 적용
                        if (m.getCustomTitle() != null && !m.getCustomTitle().trim().isEmpty()) {
                            title = m.getCustomTitle().trim();
                        }
                    }

                    if (lastMsgOpt.isPresent()) {
                        ChatMessage lastMsg = lastMsgOpt.get();
                        senderName = lastMsg.getSenderNickname();
                        // 오픈 채팅인 경우에만 마지막 채팅자의 프로필 이미지 번호 사용 (개인 채팅은 위에서 이미 결정됨)
                        if (room.getType() != ChatRoomType.PERSONAL) {
                            senderProfileImageNumber = lastMsg.getSender().getFireId();
                        }
                        lastMessageTime = lastMsg.getCreateDate();
                        lastMessageContent = lastMsg.getContent();
                    }

                    int memberCount = chatRoomMemberRepository.countByChatRoomAndStatus(room, ChatMemberStatus.JOINED);

                    return MyChatRoomResponseDto.builder()
                            .roomId(room.getId())
                            .title(title)
                            .type(room.getType())
                            .identityMode(room.getResolvedIdentityMode())
                            .lastMessage(lastMessageContent)
                            .lastMessageTime(lastMessageTime)
                            .unreadCount(unreadCount)
                            .senderName(senderName)
                            .senderProfileImageNumber(senderProfileImageNumber)
                            .participantProfileImageNumbers(participantProfileImageNumbers)
                            .isOwner(room.getCreator().getId().equals(memberId))
                            .isOfficial(room.isOfficial())
                            .joinClosed(room.isJoinClosed())
                            .currentParticipants(memberCount)
                            .thumbnailUrl(room.getThumbnailUrl())
                            .friendAlias(friendAlias)
                            .pushEnabled(pushEnabled)
                            .notificationMode(m.getResolvedNotificationMode())
                            .build();
                })
                .sorted(Comparator.comparing(MyChatRoomResponseDto::getLastMessageTime, Comparator.reverseOrder()))
                .collect(Collectors.toList());
    }

    @Transactional
    public ChatRoomResponseDto getOrCreatePersonalChatRoom(PersonalChatRoomRequestDto requestDto, Long memberId) {
        Member requester = memberRepository.findById(memberId)
                .orElseThrow(() -> new MyException(MyErrorCode.USER_NOT_FOUND));

        List<Long> targetFriendIds = requestDto.getTargetFriendIds();
        if (targetFriendIds == null || targetFriendIds.isEmpty()) {
            throw new MyException(MyErrorCode.EMPTY_REQUEST);
        }

        List<Long> targetIds = targetFriendIds.stream()
                .map(friendId -> {
                    Friend friend = friendRepository.findById(friendId)
                            .orElseThrow(() -> new MyException(MyErrorCode.NOT_FOUND_FRIEND_REQUEST));
                    if (!friend.getRequester().getId().equals(memberId) && !friend.getReceiver().getId().equals(memberId)) {
                        throw new MyException(MyErrorCode.HAS_NOT_FRIEND_AUTHORIZATION);
                    }
                    if (friend.getStatus() != FriendStatus.ACCEPTED) {
                        throw new MyException(MyErrorCode.NOT_FRIEND);
                    }
                    return friend.getRequester().getId().equals(memberId) ? friend.getReceiver().getId() : friend.getRequester().getId();
                }).collect(Collectors.toList());

        if (targetIds.contains(memberId)) {
            throw new MyException(MyErrorCode.NOT_SELF_CHAT); // 자기 자신과는 채팅방을 만들 수 없음
        }

        // 차단 여부 확인 (개인 채팅인 경우)
        for (Long targetId : targetIds) {
            Member target = memberRepository.findById(targetId)
                    .orElseThrow(() -> new MyException(MyErrorCode.USER_NOT_FOUND));
            if (blockRepository.existsByBlockerAndBlocked(requester, target) ||
                    blockRepository.existsByBlockerAndBlocked(target, requester)) {
                throw new MyException(MyErrorCode.USER_NOT_FOUND); // 검색과 동일하게 USER_NOT_FOUND로 응답
            }
        }

        boolean isOfficial = false;
        if (requestDto.isAdminMode()) {
            if (!requester.getRoles().contains("ROLE_ADMIN")) {
                throw new MyException(MyErrorCode.NOT_ADMIN);
            }
            // 운영자 채팅 대상 확인 (운영자끼리는 불가능)
            for (Long targetId : targetIds) {
                Member target = memberRepository.findById(targetId)
                        .orElseThrow(() -> new MyException(MyErrorCode.USER_NOT_FOUND));
                if (target.getRoles().contains("ROLE_ADMIN")) {
                    throw new MyException(MyErrorCode.INVALID_OFFICIAL_CHAT_TARGET);
                }
            }
            isOfficial = true;
        }

        Set<Long> allMemberIds = new HashSet<>(targetIds);
        allMemberIds.add(memberId);

        // 기존 채팅방 확인
        if (isOfficial) {
            // 공식 상담방인 경우, 대상 학생이 포함된 기존 공식 방이 있는지 확인 (통합 상담방 모델)
            for (Long targetId : targetIds) {
                Member target = memberRepository.findById(targetId)
                        .orElseThrow(() -> new MyException(MyErrorCode.USER_NOT_FOUND));
                List<ChatRoomMember> targetJoinedRooms = chatRoomMemberRepository.findAllByMemberAndStatus(target,
                        ChatMemberStatus.JOINED);
                for (ChatRoomMember tm : targetJoinedRooms) {
                    ChatRoom room = tm.getChatRoom();
                    if (room.getType() == ChatRoomType.PERSONAL && room.isOfficial()) {
                        // 이미 관리자가 참여 중인지 확인
                        if (!chatRoomMemberRepository.existsByChatRoomAndMember(room, requester)) {
                            ChatRoomMember newAdminMember = ChatRoomMember.builder()
                                    .chatRoom(room)
                                    .member(requester)
                                    .build();
                            chatRoomMemberRepository.save(newAdminMember);
                        }
                        Long currentParticipants = (long) chatRoomMemberRepository.countByChatRoomAndStatus(room,
                                ChatMemberStatus.JOINED);
                        boolean isOwner = room.getCreator().getId().equals(memberId);
                        boolean pushEnabled = tm.getPushEnabled() != null ? tm.getPushEnabled() : true;
                        return ChatRoomResponseDto.of(room, currentParticipants.intValue(), getSenderHash(room.getId(), memberId),
                                isOwner, pushEnabled);
                    }
                }
            }
        } else {
            // 일반 개인 채팅방인 경우, 정확히 멤버가 일치하는 방 찾기
            List<ChatRoomMember> myJoinedRooms = chatRoomMemberRepository.findAllByMemberAndStatus(requester,
                    ChatMemberStatus.JOINED);
            for (ChatRoomMember m : myJoinedRooms) {
                ChatRoom room = m.getChatRoom();
                if (room.getType() == ChatRoomType.PERSONAL && !room.isOfficial()) {
                    List<ChatRoomMember> roomMembers = chatRoomMemberRepository.findAllByChatRoomAndStatus(room,
                            ChatMemberStatus.JOINED);
                    Set<Long> roomMemberIds = roomMembers.stream().map(cm -> cm.getMember().getId())
                            .collect(Collectors.toSet());
                    if (roomMemberIds.equals(allMemberIds)) {
                        int memberCount = chatRoomMemberRepository.countByChatRoomAndStatus(room,
                                ChatMemberStatus.JOINED);
                        boolean isOwner = room.getCreator().getId().equals(memberId);
                        boolean pushEnabled = m.getPushEnabled() != null ? m.getPushEnabled() : true;
                        return ChatRoomResponseDto.of(room, memberCount, getSenderHash(room.getId(), memberId),
                                isOwner, pushEnabled);
                    }
                }
            }
        }

        // 친구 여부 확인 (공식 모드 아닐 때만)
        if (!isOfficial) {
            for (Long targetId : targetIds) {
                Member target = memberRepository.findById(targetId)
                        .orElseThrow(() -> new MyException(MyErrorCode.USER_NOT_FOUND));
                boolean isFriend = friendRepository.existsByRequesterAndReceiverAndStatus(requester, target,
                        FriendStatus.ACCEPTED) ||
                        friendRepository.existsByRequesterAndReceiverAndStatus(target, requester,
                                FriendStatus.ACCEPTED);
                if (!isFriend) {
                    throw new MyException(MyErrorCode.NOT_FRIEND);
                }
            }
        }

        // 새 채팅방 생성
        String title = requestDto.getTitle();
        if (isOfficial) {
            title = "INTIP 운영자";
        } else if (title == null || title.trim().isEmpty()) {
            title = "";
        } else {
            title = title.trim();
        }

        ChatRoom chatRoom = ChatRoom.builder()
                .title(title)
                .maxCapacity(100) // 개인톡/단톡은 넉넉하게
                .isAnonymous(false)
                .identityMode(ChatIdentityMode.REAL_NAME)
                .type(ChatRoomType.PERSONAL)
                .creator(requester)
                .isOfficial(isOfficial)
                .build();
        chatRoomRepository.save(chatRoom);

        String initialCustomTitle = (!isOfficial && title != null && !title.trim().isEmpty()) ? title.trim() : null;

        for (Long id : allMemberIds) {
            Member member = memberRepository.findById(id)
                    .orElseThrow(() -> new MyException(MyErrorCode.USER_NOT_FOUND));
            ChatRoomMember chatRoomMember = ChatRoomMember.builder()
                    .chatRoom(chatRoom)
                    .member(member)
                    .customTitle(id.equals(memberId) ? initialCustomTitle : null)
                    .build();
            chatRoomMemberRepository.save(chatRoomMember);
        }

        return ChatRoomResponseDto.of(chatRoom, allMemberIds.size(), getSenderHash(chatRoom.getId(), memberId), true, true);
    }

    @Transactional
    public ChatRoomResponseDto createOrGetPersonalChatRoomFromParticipant(Long roomId, Long chatRoomMemberId, Long memberId) {
        ChatRoom sourceRoom = chatRoomRepository.findById(roomId)
                .orElseThrow(() -> new MyException(MyErrorCode.NOT_FOUND_CHATROOM));

        Member requester = memberRepository.findById(memberId)
                .orElseThrow(() -> new MyException(MyErrorCode.USER_NOT_FOUND));

        ChatRoomMember requesterInSource = chatRoomMemberRepository.findByChatRoomAndMember(sourceRoom, requester)
                .orElseThrow(() -> new MyException(MyErrorCode.NOT_CHATROOM_MEMBER));
        if (requesterInSource.getStatus() != ChatMemberStatus.JOINED) {
            throw new MyException(MyErrorCode.NOT_CHATROOM_MEMBER);
        }

        ChatRoomMember targetInSource = chatRoomMemberRepository.findById(chatRoomMemberId)
                .orElseThrow(() -> new MyException(MyErrorCode.NOT_CHATROOM_MEMBER));
        if (!targetInSource.getChatRoom().getId().equals(roomId)) {
            throw new MyException(MyErrorCode.NOT_CHATROOM_MEMBER);
        }
        if (targetInSource.getStatus() != ChatMemberStatus.JOINED) {
            throw new MyException(MyErrorCode.NOT_CHATROOM_MEMBER);
        }

        Member target = targetInSource.getMember();
        if (target.getId().equals(memberId)) {
            throw new MyException(MyErrorCode.NOT_SELF_CHAT);
        }
        if (isOfficialPersonalAdmin(sourceRoom, target)) {
            throw new MyException(MyErrorCode.INVALID_OFFICIAL_CHAT_TARGET);
        }

        if (blockRepository.existsByBlockerAndBlocked(requester, target) ||
                blockRepository.existsByBlockerAndBlocked(target, requester)) {
            throw new MyException(MyErrorCode.USER_NOT_FOUND);
        }

        ChatIdentityMode targetMode = sourceRoom.getResolvedIdentityMode();
        boolean isAnonymous = targetMode.isAnonymous();
        boolean isolateBySourceRoom = targetMode != ChatIdentityMode.REAL_NAME;

        // 1. 기존에 개설된 동일 조건의 1대1 방이 있는지 검색 (출발 방 identityMode 유지)
        ChatRoom existingRoom = null;
        List<ChatRoomMember> myJoinedRooms = chatRoomMemberRepository.findAllByMemberAndStatus(requester, ChatMemberStatus.JOINED);
        for (ChatRoomMember m : myJoinedRooms) {
            ChatRoom room = m.getChatRoom();
            if (room.getType() == ChatRoomType.PERSONAL && !room.isOfficial()) {
                if (room.getResolvedIdentityMode() == targetMode) {
                    if (!isolateBySourceRoom || (room.getSourceRoom() != null && room.getSourceRoom().getId().equals(roomId))) {
                        List<ChatRoomMember> roomMembers = chatRoomMemberRepository.findAllByChatRoomAndStatus(room, ChatMemberStatus.JOINED);
                        Set<Long> roomMemberIds = roomMembers.stream().map(cm -> cm.getMember().getId()).collect(Collectors.toSet());
                        Set<Long> bothIds = Set.of(memberId, target.getId());
                        if (roomMemberIds.equals(bothIds)) {
                            existingRoom = room;
                            break;
                        }
                    }
                }
            }
        }

        if (existingRoom != null) {
            boolean isOwner = existingRoom.getCreator().getId().equals(memberId);
            ChatRoomMember myMemberInNew = chatRoomMemberRepository.findByChatRoomAndMember(existingRoom, requester).orElseThrow();
            boolean pushEnabled = myMemberInNew.getPushEnabled() != null ? myMemberInNew.getPushEnabled() : true;
            return ChatRoomResponseDto.of(existingRoom, 2, getSenderHash(existingRoom.getId(), memberId), isOwner, pushEnabled);
        }

        // 2. 신규 채팅방 생성
        ChatRoom newRoom = ChatRoom.builder()
                .title("")
                .maxCapacity(100)
                .isAnonymous(isAnonymous)
                .identityMode(targetMode)
                .type(ChatRoomType.PERSONAL)
                .creator(requester)
                .isOfficial(false)
                .sourceRoom(isolateBySourceRoom ? sourceRoom : null)
                .build();
        chatRoomRepository.save(newRoom);

        // 3. 참여 멤버들 등록
        ChatRoomMember newRequesterMember = ChatRoomMember.builder()
                .chatRoom(newRoom)
                .member(requester)
                .build();
        chatRoomMemberRepository.save(newRequesterMember);

        ChatRoomMember newTargetMember = ChatRoomMember.builder()
                .chatRoom(newRoom)
                .member(target)
                .build();
        chatRoomMemberRepository.save(newTargetMember);

        // 4. 익명 방일 경우, 출발지 단체방/오픈방에서 사용하던 닉네임을 DB와 Redis 양쪽에 연동/복사
        if (isAnonymous) {
            String requesterAnon = resolveAnonymousNickname(sourceRoom, requesterInSource, requester.getId());
            String targetAnon = resolveAnonymousNickname(sourceRoom, targetInSource, target.getId());
            newRequesterMember.assignAnonymousNickname(requesterAnon);
            newTargetMember.assignAnonymousNickname(targetAnon);
            chatRedisService.cacheAnonymousNickname(newRoom.getId(), requester.getId(), requesterAnon);
            chatRedisService.cacheAnonymousNickname(newRoom.getId(), target.getId(), targetAnon);
        }

        return ChatRoomResponseDto.of(newRoom, 2, getSenderHash(newRoom.getId(), memberId), true, true);
    }

    @Transactional
    public ChatRoomResponseDto createChatRoom(ChatRoomCreateRequestDto requestDto, MultipartFile thumbnail, Long memberId) {
        Member creator = memberRepository.findById(memberId)
                .orElseThrow(() -> new MyException(MyErrorCode.USER_NOT_FOUND));

        ChatIdentityMode identityMode = requestDto.resolveIdentityMode();
        if (requestDto.getType() == ChatRoomType.OPEN && identityMode == ChatIdentityMode.REAL_NAME) {
            throw new MyException(MyErrorCode.INVALID_INPUT);
        }

        ChatRoom chatRoom = ChatRoom.builder()
                .title(requestDto.getTitle())
                .description(requestDto.getDescription())
                .maxCapacity(requestDto.getResolvedMaxCapacity())
                .isAnonymous(identityMode.isAnonymous())
                .identityMode(identityMode)
                .type(requestDto.getType())
                .creator(creator)
                .isOfficial(false)
                .thumbnailUrl(requestDto.getThumbnailUrl())
                .build();
        chatRoomRepository.save(chatRoom);

        if (thumbnail != null && !thumbnail.isEmpty()) {
            try {
                String thumbnailUrl = imageService.saveChatRoomThumbnail(chatRoom.getId(), thumbnail, imagePath);
                chatRoom.updateInfo(chatRoom.getTitle(), chatRoom.getDescription(), thumbnailUrl, chatRoom.getMaxCapacity());
            } catch (IOException e) {
                log.error("채팅방 생성 썸네일 저장 중 오류 발생: ", e);
                throw new MyException(MyErrorCode.INVALID_INPUT);
            }
        }

        ChatRoomMember chatRoomMember = ChatRoomMember.builder()
                .chatRoom(chatRoom)
                .member(creator)
                .build();
        chatRoomMemberRepository.save(chatRoomMember);

        return ChatRoomResponseDto.of(chatRoom, 1, getSenderHash(chatRoom.getId(), memberId), true, true);
    }

    @Transactional
    public ChatRoomResponseDto joinChatRoom(Long roomId, Long memberId) {
        ChatRoom chatRoom = chatRoomRepository.findByIdForUpdate(roomId)
                .orElseThrow(() -> new MyException(MyErrorCode.NOT_FOUND_CHATROOM));

        if (chatRoom.getStatus() == ChatRoomStatus.CLOSED) {
            throw new MyException(MyErrorCode.CHATROOM_CLOSED);
        }

        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new MyException(MyErrorCode.USER_NOT_FOUND));

        Optional<ChatRoomMember> existingMember = chatRoomMemberRepository.findByChatRoomAndMember(chatRoom, member);
        boolean isAlreadyJoined = existingMember.isPresent() && existingMember.get().getStatus() == ChatMemberStatus.JOINED;
        boolean isAdmin = member.getRoles() != null && member.getRoles().contains("ROLE_ADMIN");
        boolean isCreator = chatRoom.getCreator() != null && chatRoom.getCreator().getId().equals(memberId);

        if (!isAlreadyJoined && !isAdmin && !isCreator && chatRoomAutoJoinRuleRepository != null) {
            Optional<ChatRoomAutoJoinRule> ruleOpt = chatRoomAutoJoinRuleRepository.findByChatRoomId(roomId);
            if (ruleOpt.isPresent()) {
                ChatRoomAutoJoinRule rule = ruleOpt.get();
                if (!rule.isDiscoverable() && !rule.matchesMember(member)) {
                    throw new MyException(MyErrorCode.NOT_ELIGIBLE_CHATROOM_MEMBER);
                }
            }
        }

        if (existingMember.isPresent()) {
            ChatRoomMember m = existingMember.get();
            if (m.getStatus() == ChatMemberStatus.KICKED) {
                throw new MyException(MyErrorCode.KICKED_CHATROOM_MEMBER); // 강퇴당한 경우 재입장 불가
            }
            if (m.getStatus() == ChatMemberStatus.LEFT) {
                if (chatRoom.isJoinClosed()) {
                    throw new MyException(MyErrorCode.CHATROOM_JOIN_CLOSED);
                }
                int currentParticipants = chatRoomMemberRepository.countByChatRoomAndStatus(chatRoom, ChatMemberStatus.JOINED);
                if (currentParticipants >= chatRoom.getMaxCapacity()) {
                    throw new MyException(MyErrorCode.CHATROOM_FULL);
                }
                m.rejoin();
                if (!(chatRoom.isOfficial() && isAdminMember(member))) {
                    String displayName = resolveDisplayName(chatRoom, member, m);
                    saveAndBroadcastSystemMessage(chatRoom, member, m.getId(), displayName + "님이 들어왔어요.");
                }
            }
            int memberCount = chatRoomMemberRepository.countByChatRoomAndStatus(chatRoom, ChatMemberStatus.JOINED);
            boolean isOwner = chatRoom.getCreator().getId().equals(memberId);
            boolean pushEnabled = m.getPushEnabled() != null ? m.getPushEnabled() : true;
            return ChatRoomResponseDto.of(chatRoom, memberCount, getSenderHash(roomId, memberId), isOwner, pushEnabled);
        }

        if (chatRoom.isJoinClosed()) {
            throw new MyException(MyErrorCode.CHATROOM_JOIN_CLOSED);
        }

        int totalParticipants = chatRoomMemberRepository.countByChatRoomAndStatus(chatRoom, ChatMemberStatus.JOINED);
        if (totalParticipants >= chatRoom.getMaxCapacity()) {
            throw new MyException(MyErrorCode.CHATROOM_FULL);
        }

        ChatRoomMember chatRoomMember = ChatRoomMember.builder()
                .chatRoom(chatRoom)
                .member(member)
                .build();
        chatRoomMemberRepository.save(chatRoomMember);
        if (!(chatRoom.isOfficial() && isAdminMember(member))) {
            String displayName = resolveDisplayName(chatRoom, member, chatRoomMember);
            saveAndBroadcastSystemMessage(chatRoom, member, chatRoomMember.getId(), displayName + "님이 들어왔어요.");
        }

        boolean isOwner = chatRoom.getCreator().getId().equals(memberId);
        int finalParticipants = chatRoomMemberRepository.countByChatRoomAndStatus(chatRoom, ChatMemberStatus.JOINED);
        boolean pushEnabled = chatRoomMember.getPushEnabled() != null ? chatRoomMember.getPushEnabled() : true;
        return ChatRoomResponseDto.of(chatRoom, finalParticipants, getSenderHash(roomId, memberId), isOwner, pushEnabled);
    }

    @Transactional
    public void leaveChatRoom(Long roomId, Long memberId) {
        ChatRoom chatRoom = chatRoomRepository.findByIdForUpdate(roomId)
                .orElseThrow(() -> new MyException(MyErrorCode.NOT_FOUND_CHATROOM));
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new MyException(MyErrorCode.USER_NOT_FOUND));

        ChatRoomMember chatRoomMember = chatRoomMemberRepository.findByChatRoomAndMember(chatRoom, member)
                .orElseThrow(() -> new MyException(MyErrorCode.NOT_CHATROOM_MEMBER));

        leaveMembershipAndReconcileOwner(chatRoom, chatRoomMember);
    }

    @Transactional
    public void leaveAllJoinedRoomsForWithdrawal(Long memberId) {
        List<ChatRoomMember> joinedMemberships = chatRoomMemberRepository
                .findAllByMemberIdAndStatusWithRoom(memberId, ChatMemberStatus.JOINED);
        for (ChatRoomMember membership : joinedMemberships) {
            Long roomId = membership.getChatRoom().getId();
            chatRoomRepository.findByIdForUpdate(roomId)
                    .ifPresent(lockedRoom -> leaveMembershipAndReconcileOwner(lockedRoom, membership));
        }
    }

    private void leaveMembershipAndReconcileOwner(ChatRoom chatRoom, ChatRoomMember chatRoomMember) {
        if (chatRoomMember.getStatus() != ChatMemberStatus.JOINED) {
            return;
        }
        Long roomId = chatRoom.getId();
        Long leavingMemberId = chatRoomMember.getMember().getId();

        chatRoomMember.leave();
        chatRedisService.removeAllUserSessionsFromRoom(roomId, leavingMemberId);

        if (chatRoom.getType() == ChatRoomType.OPEN
                && !chatRoom.isOfficial()
                && chatRoom.getStatus() == ChatRoomStatus.ACTIVE) {
            Optional<ChatRoomMember> nextOwnerOpt = chatRoomMemberRepository
                    .findFirstByChatRoomAndStatusOrderByIdAsc(chatRoom, ChatMemberStatus.JOINED);
            if (nextOwnerOpt.isEmpty()) {
                chatRoom.close();
            } else if (chatRoom.getCreator() != null && chatRoom.getCreator().getId().equals(leavingMemberId)) {
                ChatRoomMember nextOwner = nextOwnerOpt.get();
                chatRoom.updateCreator(nextOwner.getMember());
                String nextOwnerName = resolveDisplayName(chatRoom, nextOwner.getMember(), nextOwner);
                saveAndBroadcastSystemMessage(
                        chatRoom,
                        nextOwner.getMember(),
                        nextOwner.getId(),
                        "방장이 나가서 " + nextOwnerName + "님이 새 방장이 되었어요."
                );
            }
        }

        broadcastReadUpdate(roomId);
    }

    @Transactional
    public void closeChatRoom(Long roomId, Long memberId) {
        ChatRoom chatRoom = chatRoomRepository.findById(roomId)
                .orElseThrow(() -> new MyException(MyErrorCode.NOT_FOUND_CHATROOM));

        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new MyException(MyErrorCode.USER_NOT_FOUND));

        // 방장이거나 관리자인지 확인
        boolean isAdmin = member.getRoles().contains("ROLE_ADMIN");
        if (!chatRoom.getCreator().getId().equals(memberId) && !isAdmin) {
            throw new MyException(MyErrorCode.NOT_CHATROOM_OWNER);
        }

        if (chatRoom.getType() != ChatRoomType.OPEN) {
            throw new MyException(MyErrorCode.HAS_NOT_POST_AUTHORIZATION);
        }

        chatRoom.close();
    }

    @Transactional(readOnly = true)
    public List<ChatRoomMemberResponseDto> getParticipants(Long roomId, Long memberId) {
        ChatRoom chatRoom = chatRoomRepository.findById(roomId)
                .orElseThrow(() -> new MyException(MyErrorCode.NOT_FOUND_CHATROOM));
        Member requester = memberRepository.findById(memberId)
                .orElseThrow(() -> new MyException(MyErrorCode.USER_NOT_FOUND));
        requireJoinedMember(chatRoom, requester);

        List<ChatRoomMember> members = chatRoomMemberRepository.findAllByChatRoomAndStatus(chatRoom,
                ChatMemberStatus.JOINED);

        boolean isAnonymousRoom = chatRoom.getResolvedIdentityMode().isAnonymous();
        Map<Long, String> friendAliasMap = isAnonymousRoom
                ? Collections.emptyMap()
                : buildMyFriendAliasMap(requester);

        return members.stream().map(m -> {
            Member member = m.getMember();
            String nickname = resolveDisplayName(chatRoom, member, m);
            boolean isOfficialAdmin = isOfficialPersonalAdmin(chatRoom, member);
            boolean hideIdentity = isAnonymousRoom || isOfficialAdmin;
            String friendAlias = hideIdentity ? null : friendAliasMap.get(member.getId());

            return ChatRoomMemberResponseDto.builder()
                    .nickname(nickname)
                    .chatRoomMemberId(m.getId())
                    .studentId(hideIdentity ? null : member.resolveChatStudentId())
                    .fireId(hideIdentity ? null : member.getFireId())
                    .isMe(member.getId().equals(memberId))
                    .isOwner(!chatRoom.isOfficial() && member.getId().equals(chatRoom.getCreator().getId()))
                    .isAdmin(isOfficialAdmin)
                    .friendAlias(friendAlias)
                    .build();
        }).collect(Collectors.toList());
    }

    @Transactional
    public ChatRoomResponseDto getChatRoomMessages(Long roomId, Long memberId) {
        ChatRoom chatRoom = chatRoomRepository.findById(roomId)
                .orElseThrow(() -> new MyException(MyErrorCode.NOT_FOUND_CHATROOM));
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new MyException(MyErrorCode.USER_NOT_FOUND));

        ChatRoomMember chatRoomMember = requireJoinedMember(chatRoom, member);

        List<ChatRoomMember> roomMembersForMapping = chatRoomMemberRepository.findAllByChatRoom(chatRoom);
        Map<Long, Long> chatRoomMemberIdToMemberIdMap = roomMembersForMapping.stream()
                .collect(Collectors.toMap(ChatRoomMember::getId, rm -> rm.getMember().getId(), (e1, e2) -> e1));
        Map<Long, Long> memberIdToChatRoomMemberIdMap = roomMembersForMapping.stream()
                .collect(Collectors.toMap(rm -> rm.getMember().getId(), ChatRoomMember::getId, (e1, e2) -> e1));

        List<ChatMessageResponseDto> messages = new ArrayList<>();
        List<String> cachedMessagesJson = chatRedisService.getRecentMessages(roomId);

        for (String messageJson : cachedMessagesJson) {
            try {
                messages.add(objectMapper.readValue(messageJson, ChatMessageResponseDto.class));
            } catch (JsonProcessingException e) {
                log.error("캐시 메시지 역직렬화 오류: {}", messageJson, e);
            }
        }

        if (messages.isEmpty()) {
            List<ChatMessage> dbMessages = chatMessageRepository.findTop50ByChatRoomOrderByCreateDateDesc(chatRoom);
            messages.addAll(dbMessages.stream()
                    .map(msg -> convertToDto(msg, memberIdToChatRoomMemberIdMap))
                    .collect(Collectors.toList()));
        }

        messages.sort(Comparator.comparing(ChatMessageResponseDto::getMessageId,
                Comparator.nullsLast(Comparator.naturalOrder())));

        List<Long> blockedMemberIds = blockRepository.findAllByBlocker(member).stream()
                .map(b -> b.getBlocked().getId()).collect(Collectors.toList());
        Set<String> blockedHashes = blockedMemberIds.stream()
                .map(blockedId -> getSenderHash(roomId, blockedId))
                .collect(Collectors.toSet());

        List<Long> sortedReadIds = getSortedLastReadMessageIds(chatRoom);

        // 친구 별명 매핑을 위한 친구 목록 조회 (익명 방이 아닐 때만)
        Map<Long, String> friendAliasMap = chatRoom.isAnonymous()
                ? Collections.emptyMap()
                : buildMyFriendAliasMap(member);

        int memberCount = sortedReadIds.size();
        boolean isOwner = chatRoom.getCreator().getId().equals(memberId);

        String title = chatRoom.getTitle();
        String friendAlias = null;
        Long otherMemberId = null;
        if (chatRoom.getType() == ChatRoomType.PERSONAL) {
            if (chatRoom.isOfficial() && !member.getRoles().contains("ROLE_ADMIN")) {
                title = "INTIP 운영자";
            } else {
                List<ChatRoomMember> roomParticipants = chatRoomMemberRepository.findAllByChatRoomAndStatus(chatRoom,
                        ChatMemberStatus.JOINED);
                if (roomParticipants.size() == 2) {
                    Optional<ChatRoomMember> otherMemberOpt = roomParticipants.stream()
                            .filter(m -> !m.getMember().getId().equals(memberId))
                            .findFirst();
                    if (otherMemberOpt.isPresent()) {
                        ChatRoomMember otherRoomMember = otherMemberOpt.get();
                        Member otherMember = otherRoomMember.getMember();
                        otherMemberId = otherMember.getId();
                        title = resolveDisplayName(chatRoom, otherMember, otherRoomMember);
                        if (!chatRoom.getResolvedIdentityMode().isAnonymous()) {
                            friendAlias = friendAliasMap.get(otherMember.getId());
                        }
                    } else {
                        title = "알 수 없음";
                    }
                } else if (roomParticipants.size() > 2) {
                    title = roomParticipants.stream()
                            .filter(m -> !m.getMember().getId().equals(memberId))
                            .map(crm -> resolveDisplayName(chatRoom, crm.getMember(), crm))
                            .collect(Collectors.joining(", "));
                }

                // 본인의 커스텀 방 제목이 있으면 최우선 적용
                if (chatRoomMember.getCustomTitle() != null && !chatRoomMember.getCustomTitle().trim().isEmpty()) {
                    title = chatRoomMember.getCustomTitle().trim();
                }
            }
        } else {
            // 오픈채팅방의 경우에도 개인이 커스텀 방 제목을 설정했으면 우선 적용
            if (chatRoomMember.getCustomTitle() != null && !chatRoomMember.getCustomTitle().trim().isEmpty()) {
                title = chatRoomMember.getCustomTitle().trim();
            }
        }

        final String finalFriendAlias = friendAlias;
        final Long finalOtherMemberId = otherMemberId;
        final String myHash = getSenderHash(roomId, memberId);

        List<ChatMessageResponseDto> filteredMessages = messages.stream()
                .filter(msg -> msg.getSenderHash() == null || !blockedHashes.contains(msg.getSenderHash()))
                .toList();

        // 투 포인터로 unreadCount 일괄 계산 (O(M + N))
        // filteredMessages와 sortedReadIds 모두 오름차순 정렬 상태
        List<ChatMessageResponseDto> enrichedMessages = new ArrayList<>(filteredMessages.size());
        int readPtr = 0;
        List<Long> messageIds = filteredMessages.stream()
                .map(ChatMessageResponseDto::getMessageId)
                .filter(Objects::nonNull)
                .toList();
        Map<Long, List<ChatReactionSummaryDto>> reactionsMap = chatMessageReactionService != null
                ? chatMessageReactionService.buildReactionSummaryMap(messageIds, memberId)
                : Collections.emptyMap();

        int totalReaders = sortedReadIds.size();
        for (ChatMessageResponseDto msg : filteredMessages) {
            Long msgId = msg.getMessageId();
            if (msgId != null) {
                while (readPtr < totalReaders && sortedReadIds.get(readPtr) < msgId) {
                    readPtr++;
                }
            }
            int unread = (msgId != null && !SYSTEM_SENDER_NICKNAME.equals(msg.getSenderNickname())) ? readPtr : 0;
            boolean isOfficialBroadcast = OFFICIAL_ADMIN_NICKNAME.equals(msg.getSenderNickname());

            String senderAlias = null;
            if (!chatRoom.isAnonymous() && !isOfficialBroadcast) {
                if (msg.getSenderChatRoomMemberId() != null) {
                    Long actualSenderMemberId = chatRoomMemberIdToMemberIdMap.get(msg.getSenderChatRoomMemberId());
                    if (actualSenderMemberId != null) {
                        senderAlias = friendAliasMap.get(actualSenderMemberId);
                    }
                }
                if (senderAlias == null && finalOtherMemberId != null && !myHash.equals(msg.getSenderHash())) {
                    senderAlias = finalFriendAlias;
                }
            }

            enrichedMessages.add(ChatMessageResponseDto.builder()
                    .messageId(msg.getMessageId())
                    .roomId(msg.getRoomId())
                    .senderNickname(msg.getSenderNickname())
                    .senderHash(isOfficialBroadcast ? OFFICIAL_ADMIN_SENDER_HASH : msg.getSenderHash())
                    .senderChatRoomMemberId(isOfficialBroadcast ? null : msg.getSenderChatRoomMemberId())
                    .content(msg.getContent())
                    .imageCount(msg.getImageCount())
                    .unreadCount(unread)
                    .senderAlias(senderAlias)
                    .messageType(msg.getMessageType())
                    .extraData(msg.getExtraData())
                    .replyTo(msg.getReplyTo())
                    .reactions(msgId != null ? reactionsMap.getOrDefault(msgId, Collections.emptyList()) : Collections.emptyList())
                    .createDate(msg.getCreateDate())
                    .build());
        }
        messages = enrichedMessages;

        if (!messages.isEmpty()) {
            Long lastMessageId = messages.get(messages.size() - 1).getMessageId();
            if (chatRoomMember.getLastReadMessageId() == null
                    || lastMessageId > chatRoomMember.getLastReadMessageId()) {
                chatRoomMember.updateLastReadMessageId(lastMessageId);
                broadcastReadUpdate(roomId);
            }
        }

        return ChatRoomResponseDto.builder()
                .id(chatRoom.getId())
                .title(title)
                .description(chatRoom.getDescription())
                .thumbnailUrl(chatRoom.getThumbnailUrl())
                .maxCapacity(chatRoom.getMaxCapacity())
                .isAnonymous(chatRoom.getResolvedIdentityMode().isAnonymous())
                .identityMode(chatRoom.getResolvedIdentityMode())
                .type(chatRoom.getType())
                .status(chatRoom.getStatus())
                .currentParticipants(memberCount)
                .createDate(chatRoom.getCreateDate())
                .myHash(myHash)
                .isOwner(isOwner)
                .isOfficial(chatRoom.isOfficial())
                .joinClosed(chatRoom.isJoinClosed())
                .pushEnabled(chatRoomMember.getPushEnabled() != null ? chatRoomMember.getPushEnabled() : true)
                .notificationMode(chatRoomMember.getResolvedNotificationMode())
                .friendAlias(friendAlias)
                .pinnedNotice(ChatPinnedNoticeDto.from(chatRoom))
                .messages(messages)
                .build();
    }

    @Transactional(readOnly = true)
    public List<ChatMessageResponseDto> getOlderMessages(Long roomId, Long memberId, Long lastId) {
        ChatRoom chatRoom = chatRoomRepository.findById(roomId)
                .orElseThrow(() -> new MyException(MyErrorCode.NOT_FOUND_CHATROOM));
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new MyException(MyErrorCode.USER_NOT_FOUND));

        requireJoinedMember(chatRoom, member);

        List<ChatMessage> olderMessages = chatMessageRepository.findTop50ByChatRoomAndIdLessThanOrderByIdDesc(chatRoom,
                lastId);
        List<Long> sortedReadIds = getSortedLastReadMessageIds(chatRoom);

        List<Long> blockedMemberIds = blockRepository.findAllByBlocker(member).stream()
                .map(b -> b.getBlocked().getId()).collect(Collectors.toList());
        Set<String> blockedHashes = blockedMemberIds.stream()
                .map(blockedId -> getSenderHash(roomId, blockedId))
                .collect(Collectors.toSet());

        // 친구 별명 매핑을 위한 친구 목록 조회 (익명 방이 아닐 때만)
        Map<Long, String> friendAliasMap = chatRoom.isAnonymous()
                ? Collections.emptyMap()
                : buildMyFriendAliasMap(member);

        List<ChatRoomMember> roomMembersForMapping = chatRoomMemberRepository.findAllByChatRoom(chatRoom);
        Map<Long, Long> chatRoomMemberIdToMemberIdMap = roomMembersForMapping.stream()
                .collect(Collectors.toMap(ChatRoomMember::getId, rm -> rm.getMember().getId(), (e1, e2) -> e1));
        Map<Long, Long> memberIdToChatRoomMemberIdMap = roomMembersForMapping.stream()
                .collect(Collectors.toMap(rm -> rm.getMember().getId(), ChatRoomMember::getId, (e1, e2) -> e1));

        List<ChatMessageResponseDto> sortedDtos = olderMessages.stream()
                .map(msg -> convertToDto(msg, memberIdToChatRoomMemberIdMap))
                .filter(dto -> dto.getSenderHash() == null || !blockedHashes.contains(dto.getSenderHash()))
                .sorted(Comparator.comparing(ChatMessageResponseDto::getMessageId,
                        Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();

        List<Long> olderMsgIds = sortedDtos.stream()
                .map(ChatMessageResponseDto::getMessageId)
                .filter(Objects::nonNull)
                .toList();
        Map<Long, List<ChatReactionSummaryDto>> olderReactionsMap = chatMessageReactionService != null
                ? chatMessageReactionService.buildReactionSummaryMap(olderMsgIds, memberId)
                : Collections.emptyMap();

        // 투 포인터로 unreadCount 일괄 계산 (O(M + N))
        List<ChatMessageResponseDto> result = new ArrayList<>(sortedDtos.size());
        int readPtr = 0;
        int totalReaders = sortedReadIds.size();
        for (ChatMessageResponseDto dto : sortedDtos) {
            Long msgId = dto.getMessageId();
            if (msgId != null) {
                while (readPtr < totalReaders && sortedReadIds.get(readPtr) < msgId) {
                    readPtr++;
                }
            }
            int unread = (msgId != null && !SYSTEM_SENDER_NICKNAME.equals(dto.getSenderNickname())) ? readPtr : 0;
            boolean isOfficialBroadcast = OFFICIAL_ADMIN_NICKNAME.equals(dto.getSenderNickname());
            String senderAlias = null;
            if (!chatRoom.isAnonymous() && !isOfficialBroadcast && dto.getSenderChatRoomMemberId() != null) {
                Long actualSenderMemberId = chatRoomMemberIdToMemberIdMap.get(dto.getSenderChatRoomMemberId());
                if (actualSenderMemberId != null) {
                    senderAlias = friendAliasMap.get(actualSenderMemberId);
                }
            }
            result.add(ChatMessageResponseDto.builder()
                    .messageId(dto.getMessageId())
                    .roomId(dto.getRoomId())
                    .senderNickname(dto.getSenderNickname())
                    .senderHash(isOfficialBroadcast ? OFFICIAL_ADMIN_SENDER_HASH : dto.getSenderHash())
                    .senderChatRoomMemberId(isOfficialBroadcast ? null : dto.getSenderChatRoomMemberId())
                    .content(dto.getContent())
                    .imageCount(dto.getImageCount())
                    .unreadCount(unread)
                    .senderAlias(senderAlias)
                    .messageType(dto.getMessageType())
                    .extraData(dto.getExtraData())
                    .replyTo(dto.getReplyTo())
                    .reactions(msgId != null ? olderReactionsMap.getOrDefault(msgId, Collections.emptyList()) : Collections.emptyList())
                    .createDate(dto.getCreateDate())
                    .build());
        }
        return result;
    }

    @Transactional(readOnly = true)
    public List<PublicChatMessageResponseDto> getPublicMessages(Long roomId) {
        ChatRoom chatRoom = chatRoomRepository.findById(roomId)
                .orElseThrow(() -> new MyException(MyErrorCode.NOT_FOUND_CHATROOM));

        if (chatRoom.getType() != ChatRoomType.OPEN || chatRoom.getStatus() != ChatRoomStatus.ACTIVE) {
            throw new MyException(MyErrorCode.HAS_NOT_POST_AUTHORIZATION);
        }

        if (chatRoomAutoJoinRuleRepository != null) {
            Optional<ChatRoomAutoJoinRule> ruleOpt = chatRoomAutoJoinRuleRepository.findByChatRoomId(roomId);
            if (ruleOpt.isPresent() && !ruleOpt.get().isDiscoverable()) {
                throw new MyException(MyErrorCode.HAS_NOT_POST_AUTHORIZATION);
            }
        }

        boolean maskRealName = chatRoom.getResolvedIdentityMode() == ChatIdentityMode.REAL_NAME;
        List<ChatMessage> messages = chatMessageRepository.findTop2ByChatRoomOrderByCreateDateDesc(chatRoom);
        return messages.stream()
                .map(msg -> {
                    PublicChatMessageResponseDto dto = PublicChatMessageResponseDto.from(msg);
                    if (!maskRealName || SYSTEM_SENDER_NICKNAME.equals(dto.getSenderNickname())) {
                        return dto;
                    }
                    return PublicChatMessageResponseDto.builder()
                            .messageId(dto.getMessageId())
                            .senderNickname("인천대 학생")
                            .content(dto.getContent())
                            .createDate(dto.getCreateDate())
                            .imageCount(dto.getImageCount())
                            .unreadCount(dto.getUnreadCount())
                            .build();
                })
                .collect(Collectors.toList());
    }

    @Transactional
    public void updateChatRoomTitle(Long roomId, ChatRoomTitleUpdateRequestDto requestDto, Long memberId) {
        ChatRoom chatRoom = chatRoomRepository.findById(roomId)
                .orElseThrow(() -> new MyException(MyErrorCode.NOT_FOUND_CHATROOM));

        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new MyException(MyErrorCode.USER_NOT_FOUND));

        // 1. 채팅방 멤버인지 확인
        ChatRoomMember chatRoomMember = chatRoomMemberRepository.findByChatRoomAndMember(chatRoom, member)
                .orElseThrow(() -> new MyException(MyErrorCode.NOT_CHATROOM_MEMBER));

        if (chatRoomMember.getStatus() != ChatMemberStatus.JOINED) {
            throw new MyException(MyErrorCode.NOT_CHATROOM_MEMBER);
        }

        // 2. 오픈채팅인 경우 방장인지 확인 (관리자는 허용)
        if (chatRoom.getType() == ChatRoomType.OPEN) {
            boolean isAdmin = member.getRoles().contains("ROLE_ADMIN");
            if (!chatRoom.getCreator().getId().equals(memberId) && !isAdmin) {
                throw new MyException(MyErrorCode.NOT_CHATROOM_OWNER);
            }
            chatRoom.updateTitle(requestDto.getTitle());
        } else if (chatRoom.getType() == ChatRoomType.PERSONAL) {
            // 개인/단체 채팅방: 본인의 커스텀 방 제목만 수정 (다른 참여자에게 영향 없음)
            chatRoomMember.updateCustomTitle(requestDto.getTitle());
        }
    }

    @Transactional
    public void enterChatRoom(Long roomId, Long memberId) {
        enterChatRoom(roomId, memberId, null);
    }

    @Transactional
    public void enterChatRoom(Long roomId, Long memberId, String sessionId) {
        ChatRoom chatRoom = chatRoomRepository.findById(roomId)
                .orElseThrow(() -> new MyException(MyErrorCode.NOT_FOUND_CHATROOM));
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new MyException(MyErrorCode.USER_NOT_FOUND));

        // 1. JOINED 멤버인지 먼저 검증 (검증 실패 시 Redis 접속자 목록에 등록되지 않도록 함)
        ChatRoomMember chatRoomMember = requireJoinedMember(chatRoom, member);

        // 2. Redis에 활성 세션 추가
        chatRedisService.addUserSessionToRoom(roomId, memberId, sessionId);

        // 3. 안 읽은 메시지 읽음 처리 (마지막 메시지 ID로 갱신)
        chatMessageRepository.findTopByChatRoomOrderByCreateDateDesc(chatRoom).ifPresent(lastMsg -> {
            chatRoomMember.updateLastReadMessageId(lastMsg.getId());
        });

        // 4. 다른 참여자들에게 '상태 업데이트(읽음)' 신호 전송
        broadcastReadUpdate(roomId);
    }

    @Transactional
    public void exitChatRoom(Long roomId, Long memberId) {
        exitChatRoom(roomId, memberId, null);
    }

    @Transactional
    public void exitChatRoom(Long roomId, Long memberId, String sessionId) {
        if (sessionId == null || sessionId.isBlank()) {
            chatRedisService.removeAllUserSessionsFromRoom(roomId, memberId);
            return;
        }
        chatRedisService.removeUserSessionFromRoom(roomId, memberId, sessionId);
    }

    @Transactional(readOnly = true)
    public Page<OpenChatRoomResponseDto> getOpenChatRooms(Long memberId, String search, Pageable pageable) {
        Page<ChatRoom> chatRooms = chatRoomRepository.findOpenChatRooms(search, pageable);

        Set<Long> joinedRoomIds = new HashSet<>();
        List<ChatRoom> eligibleHiddenOfficials = new ArrayList<>();
        if (memberId != null) {
            Member member = memberRepository.findById(memberId)
                    .orElseThrow(() -> new MyException(MyErrorCode.USER_NOT_FOUND));
            joinedRoomIds = chatRoomMemberRepository.findAllByMemberAndStatus(member, ChatMemberStatus.JOINED)
                    .stream().map(cm -> cm.getChatRoom().getId()).collect(Collectors.toSet());

            if (pageable.getPageNumber() == 0 && chatRoomAutoJoinRuleRepository != null) {
                Set<Long> kickedRoomIds = chatRoomMemberRepository.findAllByMemberAndStatus(member, ChatMemberStatus.KICKED)
                        .stream().map(cm -> cm.getChatRoom().getId()).collect(Collectors.toSet());
                String normalizedSearch = search != null ? search.trim().toLowerCase() : "";
                List<ChatRoomAutoJoinRule> hiddenRules = chatRoomAutoJoinRuleRepository.findAllHiddenActiveRulesWithChatRoom();
                for (ChatRoomAutoJoinRule rule : hiddenRules) {
                    ChatRoom room = rule.getChatRoom();
                    if (room == null || room.getStatus() != ChatRoomStatus.ACTIVE || room.isJoinClosed()) {
                        continue;
                    }
                    if (joinedRoomIds.contains(room.getId()) || kickedRoomIds.contains(room.getId())) {
                        continue;
                    }
                    if (!rule.matchesMember(member)) {
                        continue;
                    }
                    if (!normalizedSearch.isEmpty()
                            && (room.getTitle() == null || !room.getTitle().toLowerCase().contains(normalizedSearch))) {
                        continue;
                    }
                    eligibleHiddenOfficials.add(room);
                }
                eligibleHiddenOfficials.sort(Comparator.comparing(
                        ChatRoom::getCreateDate, Comparator.nullsLast(Comparator.reverseOrder())));
            }
        }

        List<ChatRoom> combinedRooms = new ArrayList<>(eligibleHiddenOfficials.size() + chatRooms.getContent().size());
        Set<Long> seenRoomIds = new HashSet<>();
        for (ChatRoom room : eligibleHiddenOfficials) {
            if (seenRoomIds.add(room.getId())) {
                combinedRooms.add(room);
            }
        }
        int prependedCount = combinedRooms.size();
        for (ChatRoom room : chatRooms.getContent()) {
            if (seenRoomIds.add(room.getId())) {
                combinedRooms.add(room);
            }
        }

        final Set<Long> finalJoinedRoomIds = joinedRoomIds;
        List<Long> roomIds = combinedRooms.stream().map(ChatRoom::getId).toList();
        Map<Long, Integer> participantCountMap = new HashMap<>();
        if (!roomIds.isEmpty()) {
            chatRoomMemberRepository.countParticipantsByRoomIds(roomIds, ChatMemberStatus.JOINED)
                    .forEach(row -> participantCountMap.put((Long) row[0], ((Number) row[1]).intValue()));
        }

        List<OpenChatRoomResponseDto> dtos = combinedRooms.stream().map(room -> {
            int participantCount = participantCountMap.getOrDefault(room.getId(), 0);
            String ownerNickname = (memberId == null && room.getResolvedIdentityMode() == ChatIdentityMode.REAL_NAME)
                    ? "인천대 학생"
                    : getDisplayNickname(room, room.getCreator());
            boolean isJoined = finalJoinedRoomIds.contains(room.getId());
            return OpenChatRoomResponseDto.of(room, participantCount, ownerNickname, isJoined);
        }).toList();

        return new PageImpl<>(dtos, pageable, chatRooms.getTotalElements() + prependedCount);
    }

    private String getDisplayNickname(ChatRoom chatRoom, Member member) {
        ChatRoomMember membership = chatRoomMemberRepository.findByChatRoomAndMember(chatRoom, member).orElse(null);
        return resolveDisplayName(chatRoom, member, membership);
    }

    @Transactional
    public void updateRoomInfo(Long roomId, ChatRoomUpdateRequestDto requestDto, MultipartFile thumbnail, Long memberId) {
        ChatRoom chatRoom = chatRoomRepository.findById(roomId)
                .orElseThrow(() -> new MyException(MyErrorCode.NOT_FOUND_CHATROOM));
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new MyException(MyErrorCode.USER_NOT_FOUND));

        if (!chatRoom.getCreator().getId().equals(memberId) && !member.getRoles().contains("ROLE_ADMIN")) {
            throw new MyException(MyErrorCode.NOT_CHATROOM_OWNER);
        }

        int currentParticipants = chatRoomMemberRepository.countByChatRoomAndStatus(chatRoom, ChatMemberStatus.JOINED);
        int resolvedMaxCapacity = requestDto.getMaxCapacity() != null
                ? requestDto.getMaxCapacity()
                : chatRoom.getMaxCapacity();
        if (resolvedMaxCapacity < currentParticipants) {
            throw new MyException(MyErrorCode.INVALID_INPUT); // 현재 인원보다 적게 설정 불가
        }

        String thumbnailUrl = requestDto.getThumbnailUrl() != null
                ? requestDto.getThumbnailUrl()
                : chatRoom.getThumbnailUrl();
        if (thumbnail != null && !thumbnail.isEmpty()) {
            try {
                thumbnailUrl = imageService.saveChatRoomThumbnail(roomId, thumbnail, imagePath);
            } catch (IOException e) {
                log.error("채팅방 썸네일 저장 중 오류 발생: ", e);
                throw new MyException(MyErrorCode.INVALID_INPUT);
            }
        }

        chatRoom.updateInfo(requestDto.getTitle(), requestDto.getDescription(), thumbnailUrl, resolvedMaxCapacity);
        if (requestDto.getJoinClosed() != null) {
            chatRoom.updateJoinClosed(requestDto.getJoinClosed());
        }
        broadcastReadUpdate(roomId);
    }

    @Transactional
    public void delegateOwner(Long roomId, ChatRoomDelegateRequestDto requestDto, Long memberId) {
        ChatRoom chatRoom = chatRoomRepository.findById(roomId)
                .orElseThrow(() -> new MyException(MyErrorCode.NOT_FOUND_CHATROOM));
        if (chatRoom.isOfficial()) {
            throw new MyException(MyErrorCode.HAS_NOT_POST_AUTHORIZATION);
        }
        if (!chatRoom.getCreator().getId().equals(memberId)) {
            throw new MyException(MyErrorCode.NOT_CHATROOM_OWNER);
        }

        ChatRoomMember newOwnerMember = chatRoomMemberRepository.findById(requestDto.getNewOwnerChatRoomMemberId())
                .orElseThrow(() -> new MyException(MyErrorCode.NOT_CHATROOM_MEMBER));

        if (!newOwnerMember.getChatRoom().getId().equals(roomId)) {
            throw new MyException(MyErrorCode.NOT_CHATROOM_MEMBER);
        }

        if (newOwnerMember.getStatus() != ChatMemberStatus.JOINED) {
            throw new MyException(MyErrorCode.NOT_CHATROOM_MEMBER);
        }

        chatRoom.updateCreator(newOwnerMember.getMember());
        broadcastReadUpdate(roomId);
    }

    @Transactional
    public void kickMember(Long roomId, Long targetChatRoomMemberId, Long memberId) {
        ChatRoom chatRoom = chatRoomRepository.findById(roomId)
                .orElseThrow(() -> new MyException(MyErrorCode.NOT_FOUND_CHATROOM));
        Member requester = memberRepository.findById(memberId)
                .orElseThrow(() -> new MyException(MyErrorCode.USER_NOT_FOUND));
        boolean isOwner = chatRoom.getCreator().getId().equals(memberId);
        boolean isOfficialAdmin = chatRoom.isOfficial() && isAdminMember(requester);
        if (!isOwner && !isOfficialAdmin) {
            throw new MyException(MyErrorCode.NOT_CHATROOM_OWNER);
        }

        ChatRoomMember chatRoomMember = chatRoomMemberRepository.findById(targetChatRoomMemberId)
                .orElseThrow(() -> new MyException(MyErrorCode.NOT_CHATROOM_MEMBER));

        if (!chatRoomMember.getChatRoom().getId().equals(roomId)) {
            throw new MyException(MyErrorCode.NOT_CHATROOM_MEMBER);
        }

        if (chatRoomMember.getMember().getId().equals(memberId)) {
            throw new MyException(MyErrorCode.INVALID_INPUT); // 자신을 강퇴할 수 없음
        }

        if (chatRoom.isOfficial() && isAdminMember(chatRoomMember.getMember())) {
            throw new MyException(MyErrorCode.INVALID_INPUT); // 공식 채팅방 운영자는 강퇴할 수 없음
        }

        chatRoomMember.kick();
        chatRedisService.removeAllUserSessionsFromRoom(roomId, chatRoomMember.getMember().getId());
        broadcastReadUpdate(roomId);
    }

    @Transactional(readOnly = true)
    public MemberProfileResponseDto getChatRoomMemberProfile(Long roomId, Long chatRoomMemberId, Long memberId) {
        ChatRoom chatRoom = chatRoomRepository.findById(roomId)
                .orElseThrow(() -> new MyException(MyErrorCode.NOT_FOUND_CHATROOM));

        Member requester = memberRepository.findById(memberId)
                .orElseThrow(() -> new MyException(MyErrorCode.USER_NOT_FOUND));
        ChatRoomMember requesterMember = chatRoomMemberRepository.findByChatRoomAndMember(chatRoom, requester)
                .orElseThrow(() -> new MyException(MyErrorCode.NOT_CHATROOM_MEMBER));
        if (requesterMember.getStatus() != ChatMemberStatus.JOINED) {
            throw new MyException(MyErrorCode.NOT_CHATROOM_MEMBER);
        }

        ChatRoomMember targetMember = chatRoomMemberRepository.findById(chatRoomMemberId)
                .orElseThrow(() -> new MyException(MyErrorCode.NOT_CHATROOM_MEMBER));
        if (!targetMember.getChatRoom().getId().equals(roomId)) {
            throw new MyException(MyErrorCode.NOT_CHATROOM_MEMBER);
        }

        Member target = targetMember.getMember();
        // 탈퇴한 회원의 프로필은 보여주지 않는다.
        if (target.isWithdrawn()) {
            throw new MyException(MyErrorCode.USER_NOT_FOUND);
        }

        if (blockRepository.existsByBlockerAndBlocked(target, requester) ||
            blockRepository.existsByBlockerAndBlocked(requester, target)) {
            throw new MyException(MyErrorCode.USER_NOT_FOUND);
        }

        ChatIdentityMode identityMode = chatRoom.getResolvedIdentityMode();
        boolean isAnonymousRoom = identityMode.isAnonymous();
        boolean isOfficialAdmin = isOfficialPersonalAdmin(chatRoom, target);
        boolean hideIdentity = isAnonymousRoom || isOfficialAdmin;
        String nickname = resolveDisplayName(chatRoom, target, targetMember);

        String studentId = null;
        Long fireId = null;
        String friendStatus = "NONE";
        Long friendId = null;
        String friendAlias = null;
        String realName = null;
        String departmentName = null;

        if (!hideIdentity) {
            studentId = target.resolveChatStudentId();
            fireId = target.getFireId();
            departmentName = target.getResolvedDepartmentName();
            if (identityMode == ChatIdentityMode.REAL_NAME) {
                realName = target.getDisplayName();
            }

            Optional<Friend> friendOpt = friendRepository.findByRequesterAndReceiver(requester, target);
            if (friendOpt.isPresent()) {
                Friend f = friendOpt.get();
                friendStatus = f.getStatus() == FriendStatus.ACCEPTED ? "ACCEPTED" : "PENDING";
                friendId = f.getId();
                friendAlias = f.getRequesterAlias();
            } else {
                Optional<Friend> reverseFriendOpt = friendRepository.findByRequesterAndReceiver(target, requester);
                if (reverseFriendOpt.isPresent()) {
                    Friend f = reverseFriendOpt.get();
                    friendStatus = f.getStatus() == FriendStatus.ACCEPTED ? "ACCEPTED" : "RECEIVED";
                    friendId = f.getId();
                    friendAlias = f.getReceiverAlias();
                }
            }
        }

        return MemberProfileResponseDto.builder()
                .memberId(null)
                .nickname(nickname)
                .realName(realName)
                .fireId(fireId)
                .department(hideIdentity ? null : target.getDepartment())
                .departmentName(departmentName)
                .maskedStudentId(studentId)
                .friendStatus(friendStatus)
                .friendAlias(friendAlias)
                .friendId(friendId)
                .isAdmin(isOfficialAdmin)
                .build();
    }

    private record PushGroupKey(
            String title,
            String body,
            String senderName,
            boolean isMuted,
            Integer badgeCount
    ) {
    }

    private void sendChatNotification(ChatRoom room, Member sender, String senderNickname, String content) {
        // 1. 현재 방에 접속 중인 사용자 ID 목록 가져오기
        Set<String> activeUserIds = chatRedisService.getRoomUserIds(room.getId());

        // 2. 알림 대상 멤버 전체 필터링 (발신자 제외, 현재 접속자 제외, 전역+방별 실효 모드가 OFF인 멤버 제외)
        List<ChatRoomMember> joinedMembers = chatRoomMemberRepository.findAllByChatRoomAndStatus(room,
                ChatMemberStatus.JOINED);

        List<ChatRoomMember> eligibleMembers = joinedMembers.stream()
                .filter(m -> !m.getMember().getId().equals(sender.getId())) // 발신자 제외
                .filter(m -> !activeUserIds.contains(String.valueOf(m.getMember().getId()))) // 현재 접속자 제외
                .filter(m -> ChatNotificationMode.resolveEffective(
                        m.getMember().getResolvedChatNotificationMode(),
                        m.getResolvedNotificationMode()
                ) != ChatNotificationMode.OFF)
                .toList();

        if (eligibleMembers.isEmpty()) {
            return;
        }

        // 3. 커스텀 닉네임(친구 별칭) 적용 및 iOS 배지 수 배치 조회
        //    개인 비익명/비공식 방에서만 대상 멤버 전체에 대해 친구 관계를 1회 일괄 조회 (N+1 제거)
        List<Long> recipientIds = eligibleMembers.stream()
                .map(m -> m.getMember().getId())
                .toList();

        Map<Long, String> aliasByRecipientId = Collections.emptyMap();
        if (room.getType() == ChatRoomType.PERSONAL && !room.isAnonymous() && !room.isOfficial()) {
            List<Friend> friendships = friendRepository.findFriendshipsWithTargets(
                    sender.getId(), recipientIds, FriendStatus.ACCEPTED);
            Map<Long, String> tempAliasMap = new HashMap<>();
            for (Friend f : friendships) {
                if (f.getReceiver().getId().equals(sender.getId())) {
                    if (f.getRequesterAlias() != null && !f.getRequesterAlias().trim().isEmpty()) {
                        tempAliasMap.put(f.getRequester().getId(), f.getRequesterAlias());
                    }
                } else if (f.getRequester().getId().equals(sender.getId())) {
                    if (f.getReceiverAlias() != null && !f.getReceiverAlias().trim().isEmpty()) {
                        tempAliasMap.put(f.getReceiver().getId(), f.getReceiverAlias());
                    }
                }
            }
            aliasByRecipientId = tempAliasMap;
        }

        // 대규모 오픈방 DB 부하 방지를 위해 수신자가 100명 이하일 때만 배지 카운트를 배치 집계한다.
        Map<Long, Integer> badgeCountByMemberId = Collections.emptyMap();
        if (eligibleMembers.size() <= 100) {
            List<Object[]> unreadRows = chatMessageRepository.countTotalUnreadByMemberIds(recipientIds);
            if (unreadRows != null && !unreadRows.isEmpty()) {
                Map<Long, Integer> tempBadgeMap = new HashMap<>();
                for (Object[] row : unreadRows) {
                    if (row != null && row.length >= 2 && row[0] instanceof Number memberIdNum && row[1] instanceof Number countNum) {
                        tempBadgeMap.put(memberIdNum.longValue(), countNum.intValue());
                    }
                }
                badgeCountByMemberId = tempBadgeMap;
            }
        }

        boolean isOfficialPersonal = room.isOfficial() && room.getType() == ChatRoomType.PERSONAL;
        boolean isDirectPersonal = room.getType() == ChatRoomType.PERSONAL && joinedMembers.size() == 2;
        boolean isGroup = !isOfficialPersonal && !isDirectPersonal;
        long sentAt = System.currentTimeMillis();

        Map<PushGroupKey, List<Long>> pushGroup = new HashMap<>();

        for (ChatRoomMember m : eligibleMembers) {
            Long recipientId = m.getMember().getId();
            String resolvedName = aliasByRecipientId.getOrDefault(recipientId, senderNickname);
            String resolvedSenderName = isOfficialPersonal ? "INTIP 운영자" : resolvedName;

            String title;
            String body;

            if (isOfficialPersonal) {
                title = "INTIP 운영자";
                body = content;
            } else if (isDirectPersonal) {
                title = resolvedName;
                body = content;
            } else if (room.getType() == ChatRoomType.PERSONAL) {
                if (m.getCustomTitle() != null && !m.getCustomTitle().trim().isEmpty()) {
                    title = m.getCustomTitle().trim();
                } else {
                    title = (room.getTitle() == null || room.getTitle().isEmpty()) ? "그룹 채팅" : room.getTitle();
                }
                body = resolvedName + ": " + content;
            } else {
                if (m.getCustomTitle() != null && !m.getCustomTitle().trim().isEmpty()) {
                    title = m.getCustomTitle().trim();
                } else {
                    title = room.getTitle();
                }
                body = resolvedName + ": " + content;
            }

            ChatNotificationMode effectiveMode = ChatNotificationMode.resolveEffective(
                    m.getMember().getResolvedChatNotificationMode(),
                    m.getResolvedNotificationMode()
            );
            boolean isMuted = (effectiveMode == ChatNotificationMode.SILENT);
            Integer badgeCount = eligibleMembers.size() <= 100
                    ? badgeCountByMemberId.getOrDefault(recipientId, 0)
                    : null;

            PushGroupKey key = new PushGroupKey(title, body, resolvedSenderName, isMuted, badgeCount);
            pushGroup.computeIfAbsent(key, k -> new ArrayList<>()).add(recipientId);
        }

        // 4. 그룹별 비동기 푸시 발송
        pushGroup.forEach((key, memberIds) -> {
            ChatPushPayload payload = ChatPushPayload.builder()
                    .title(key.title())
                    .body(key.body())
                    .senderName(key.senderName())
                    .rawMessage(content)
                    .chatRoomId(room.getId())
                    .isGroup(isGroup)
                    .isMuted(key.isMuted())
                    .sentAt(sentAt)
                    .badgeCount(key.badgeCount())
                    .build();
            fcmAsyncService.sendAsyncChatNotification(memberIds, payload);
        });
    }

    private ChatMessageResponseDto convertToDto(ChatMessage message, Map<Long, Long> memberIdToChatRoomMemberIdMap) {
        String nickname = message.getSenderNickname();
        String senderHash;
        Long senderChatRoomMemberId;

        if (OFFICIAL_ADMIN_NICKNAME.equals(nickname)) {
            senderHash = OFFICIAL_ADMIN_SENDER_HASH;
            senderChatRoomMemberId = null;
        } else {
            if (isOfficialPersonalAdmin(message.getChatRoom(), message.getSender())) {
                nickname = chatRedisService.getOrAssignAdminNickname(message.getChatRoom().getId(),
                        message.getSender().getId());
            }
            senderHash = getSenderHash(message.getChatRoom().getId(), message.getSender().getId());
            senderChatRoomMemberId = memberIdToChatRoomMemberIdMap.get(message.getSender().getId());
        }

        return ChatMessageResponseDto.builder()
                .messageId(message.getId())
                .roomId(message.getChatRoom().getId())
                .senderNickname(nickname)
                .senderHash(senderHash)
                .senderChatRoomMemberId(senderChatRoomMemberId)
                .content(message.getContent())
                .imageCount(message.getImageCount())
                .unreadCount(0)
                .messageType(message.getMessageType())
                .extraData(message.getExtraData())
                .replyTo(ChatMessageResponseDto.toReplyPreview(message))
                .createDate(message.getCreateDate())
                .build();
    }

    @Transactional
    public boolean toggleRoomPush(Long roomId, Long memberId) {
        ChatRoom room = chatRoomRepository.findById(roomId)
                .orElseThrow(() -> new MyException(MyErrorCode.NOT_FOUND_CHATROOM));
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new MyException(MyErrorCode.USER_NOT_FOUND));

        ChatRoomMember chatRoomMember = requireJoinedMember(room, member);

        chatRoomMember.togglePush();
        return chatRoomMember.getPushEnabled();
    }

    @Transactional
    public ChatNotificationMode updateRoomNotificationMode(Long roomId, Long memberId, ChatNotificationMode mode) {
        ChatRoom room = chatRoomRepository.findById(roomId)
                .orElseThrow(() -> new MyException(MyErrorCode.NOT_FOUND_CHATROOM));
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new MyException(MyErrorCode.USER_NOT_FOUND));

        ChatRoomMember chatRoomMember = requireJoinedMember(room, member);

        chatRoomMember.updateNotificationMode(mode);
        return chatRoomMember.getResolvedNotificationMode();
    }

    @Transactional
    public ChatRoomResponseDto inviteFriends(Long roomId, ChatRoomInviteRequestDto requestDto, Long memberId) {
        ChatRoom chatRoom = chatRoomRepository.findByIdForUpdate(roomId)
                .orElseThrow(() -> new MyException(MyErrorCode.NOT_FOUND_CHATROOM));

        if (chatRoom.isAnonymous()) {
            throw new MyException(MyErrorCode.HAS_NOT_POST_AUTHORIZATION);
        }

        Member requester = memberRepository.findById(memberId)
                .orElseThrow(() -> new MyException(MyErrorCode.USER_NOT_FOUND));

        ChatRoomMember requesterMember = chatRoomMemberRepository.findByChatRoomAndMember(chatRoom, requester)
                .orElseThrow(() -> new MyException(MyErrorCode.NOT_CHATROOM_MEMBER));
        if (requesterMember.getStatus() != ChatMemberStatus.JOINED) {
            throw new MyException(MyErrorCode.NOT_CHATROOM_MEMBER);
        }

        int currentParticipants = chatRoomMemberRepository.countByChatRoomAndStatus(chatRoom, ChatMemberStatus.JOINED);
        if (currentParticipants < 3) {
            throw new MyException(MyErrorCode.INVALID_INPUT);
        }

        List<Long> targetFriendIds = requestDto.getTargetFriendIds();
        if (targetFriendIds == null || targetFriendIds.isEmpty()) {
            throw new MyException(MyErrorCode.EMPTY_REQUEST);
        }

        if (currentParticipants + targetFriendIds.size() > chatRoom.getMaxCapacity()) {
            throw new MyException(MyErrorCode.CHATROOM_FULL);
        }

        List<Member> targetMembers = new ArrayList<>();
        for (Long friendId : targetFriendIds) {
            Friend friend = friendRepository.findById(friendId)
                    .orElseThrow(() -> new MyException(MyErrorCode.NOT_FOUND_FRIEND_REQUEST));

            if (friend.getStatus() != FriendStatus.ACCEPTED) {
                throw new MyException(MyErrorCode.NOT_FRIEND);
            }

            if (!friend.getRequester().getId().equals(memberId) && !friend.getReceiver().getId().equals(memberId)) {
                throw new MyException(MyErrorCode.HAS_NOT_FRIEND_AUTHORIZATION);
            }

            Member target = friend.getRequester().getId().equals(memberId) ? friend.getReceiver() : friend.getRequester();

            if (blockRepository.existsByBlockerAndBlocked(requester, target) ||
                    blockRepository.existsByBlockerAndBlocked(target, requester)) {
                throw new MyException(MyErrorCode.USER_NOT_FOUND);
            }

            Optional<ChatRoomMember> existing = chatRoomMemberRepository.findByChatRoomAndMember(chatRoom, target);
            if (existing.isPresent() && existing.get().getStatus() == ChatMemberStatus.JOINED) {
                continue;
            }

            targetMembers.add(target);
        }

        if (targetMembers.isEmpty()) {
            throw new MyException(MyErrorCode.INVALID_INPUT);
        }

        for (Member target : targetMembers) {
            Optional<ChatRoomMember> optMember = chatRoomMemberRepository.findByChatRoomAndMember(chatRoom, target);
            if (optMember.isPresent()) {
                optMember.get().rejoin();
            } else {
                ChatRoomMember newMember = ChatRoomMember.builder()
                        .chatRoom(chatRoom)
                        .member(target)
                        .build();
                chatRoomMemberRepository.save(newMember);
            }
        }

        // 입장 알림 시스템 메시지 생성 및 발송
        String requesterDisplayName = resolveDisplayName(chatRoom, requester, requesterMember);
        String invitedNames = targetMembers.stream()
                .map(t -> resolveDisplayName(chatRoom, t, null))
                .collect(Collectors.joining(", "));
        String systemContent = requesterDisplayName + "님이 " + invitedNames + "님을 초대했습니다.";
        saveAndBroadcastSystemMessage(chatRoom, requester, requesterMember.getId(), systemContent);

        // 푸시 알림 발송 (새로 초대된 멤버들에게 알림 발송)
        List<Long> targetMemberIds = targetMembers.stream().map(Member::getId).toList();
        fcmAsyncService.sendAsyncChatNotification(
                targetMemberIds,
                chatRoom.getTitle() != null && !chatRoom.getTitle().isEmpty() ? chatRoom.getTitle() : "그룹 채팅",
                requesterDisplayName + "님이 회원님을 그룹 채팅에 초대했습니다.",
                chatRoom.getId(),
                false
        );

        int finalParticipants = chatRoomMemberRepository.countByChatRoomAndStatus(chatRoom, ChatMemberStatus.JOINED);
        boolean isOwner = chatRoom.getCreator().getId().equals(memberId);
        boolean pushEnabled = requesterMember.getPushEnabled() != null ? requesterMember.getPushEnabled() : true;
        return ChatRoomResponseDto.of(chatRoom, finalParticipants, getSenderHash(chatRoom.getId(), memberId), isOwner, pushEnabled);
    }

    private String getFriendAlias(Long viewerId, Member target) {
        if (viewerId == null || target == null) return null;

        Optional<kr.inuappcenterportal.inuportal.domain.member.model.Friend> friendOpt = friendRepository.findByRequesterAndReceiver(
                memberRepository.findById(viewerId).orElse(null), target);
        if (friendOpt.isPresent()) {
            kr.inuappcenterportal.inuportal.domain.member.model.Friend f = friendOpt.get();
            if (f.getStatus() == kr.inuappcenterportal.inuportal.domain.member.enums.FriendStatus.ACCEPTED) return f.getRequesterAlias();
        }

        Optional<kr.inuappcenterportal.inuportal.domain.member.model.Friend> reverseFriendOpt = friendRepository.findByRequesterAndReceiver(
                target, memberRepository.findById(viewerId).orElse(null));
        if (reverseFriendOpt.isPresent()) {
            kr.inuappcenterportal.inuportal.domain.member.model.Friend f = reverseFriendOpt.get();
            if (f.getStatus() == kr.inuappcenterportal.inuportal.domain.member.enums.FriendStatus.ACCEPTED) return f.getReceiverAlias();
        }

        return null;
    }
}
