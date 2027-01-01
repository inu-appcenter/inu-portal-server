package kr.inuappcenterportal.inuportal.domain.chat.service;

import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatMessage;
import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatRoom;
import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatRoomMember;
import kr.inuappcenterportal.inuportal.domain.chat.dto.ChatPinnedNoticeDto;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatMemberStatus;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatRoomType;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatMessageRepository;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatRoomMemberRepository;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatRoomRepository;
import kr.inuappcenterportal.inuportal.domain.member.model.Member;
import kr.inuappcenterportal.inuportal.domain.member.repository.MemberRepository;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyErrorCode;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class ChatRoomNoticeService {

    private static final int MAX_NOTICE_CONTENT_LENGTH = 500;

    private final ChatRoomRepository chatRoomRepository;
    private final ChatRoomMemberRepository chatRoomMemberRepository;
    private final ChatMessageRepository chatMessageRepository;
    private final MemberRepository memberRepository;
    private final ChatRoomService chatRoomService;

    @Transactional
    public ChatPinnedNoticeDto pinNotice(Long roomId, Long messageId, Long memberId) {
        ChatRoom chatRoom = chatRoomRepository.findById(roomId)
                .orElseThrow(() -> new MyException(MyErrorCode.NOT_FOUND_CHATROOM));
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new MyException(MyErrorCode.USER_NOT_FOUND));
        ChatRoomMember actorMembership = requireJoinedAndNoticePermission(chatRoom, member);

        ChatMessage message = chatMessageRepository.findById(messageId)
                .orElseThrow(() -> new MyException(MyErrorCode.INVALID_INPUT));
        if (!message.getChatRoom().getId().equals(roomId)) {
            throw new MyException(MyErrorCode.INVALID_INPUT);
        }

        String rawContent = message.getContent() != null ? message.getContent().trim() : "";
        String noticeContent;
        if (rawContent.isEmpty() && message.getImageCount() > 0) {
            noticeContent = "사진";
        } else if (rawContent.length() > MAX_NOTICE_CONTENT_LENGTH) {
            noticeContent = rawContent.substring(0, MAX_NOTICE_CONTENT_LENGTH);
        } else {
            noticeContent = rawContent;
        }

        String senderNickname = message.getSenderNickname() != null ? message.getSenderNickname() : "";
        LocalDateTime now = LocalDateTime.now();
        chatRoom.pinNotice(message.getId(), noticeContent, senderNickname, now);

        String actorDisplayName = chatRoomService.resolveDisplayNameForMember(chatRoom, member, actorMembership);
        chatRoomService.saveAndBroadcastSystemMessage(
                chatRoom,
                member,
                actorMembership.getId(),
                actorDisplayName + "님이 공지를 등록했어요."
        );
        chatRoomService.broadcastReadUpdate(roomId);

        return ChatPinnedNoticeDto.from(chatRoom);
    }

    @Transactional
    public void clearNotice(Long roomId, Long memberId) {
        ChatRoom chatRoom = chatRoomRepository.findById(roomId)
                .orElseThrow(() -> new MyException(MyErrorCode.NOT_FOUND_CHATROOM));
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new MyException(MyErrorCode.USER_NOT_FOUND));
        requireJoinedAndNoticePermission(chatRoom, member);

        chatRoom.clearNotice();
        chatRoomService.broadcastReadUpdate(roomId);
    }

    private ChatRoomMember requireJoinedAndNoticePermission(ChatRoom chatRoom, Member member) {
        ChatRoomMember membership = chatRoomMemberRepository.findByChatRoomAndMember(chatRoom, member)
                .orElseThrow(() -> new MyException(MyErrorCode.NOT_CHATROOM_MEMBER));
        if (membership.getStatus() != ChatMemberStatus.JOINED) {
            throw new MyException(MyErrorCode.NOT_CHATROOM_MEMBER);
        }
        if (chatRoom.getType() == ChatRoomType.OPEN) {
            boolean isOwner = chatRoom.getCreator() != null && chatRoom.getCreator().getId().equals(member.getId());
            boolean isAdmin = member.getRoles() != null && member.getRoles().contains("ROLE_ADMIN");
            if (!isOwner && !isAdmin) {
                throw new MyException(MyErrorCode.NOT_CHATROOM_OWNER);
            }
        }
        return membership;
    }
}
