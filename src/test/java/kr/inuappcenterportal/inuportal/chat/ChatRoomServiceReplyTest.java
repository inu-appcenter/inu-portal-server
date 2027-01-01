package kr.inuappcenterportal.inuportal.chat;

import com.fasterxml.jackson.databind.ObjectMapper;
import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatMessage;
import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatRoom;
import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatRoomMember;
import kr.inuappcenterportal.inuportal.domain.chat.dto.ChatMessageRequestDto;
import kr.inuappcenterportal.inuportal.domain.chat.dto.ChatMessageResponseDto;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatIdentityMode;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatRoomType;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatMessageRepository;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatRoomMemberRepository;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatRoomRepository;
import kr.inuappcenterportal.inuportal.domain.chat.service.ChatRedisService;
import kr.inuappcenterportal.inuportal.domain.chat.service.ChatRoomService;
import kr.inuappcenterportal.inuportal.domain.chat.service.InuChatAiService;
import kr.inuappcenterportal.inuportal.domain.firebase.service.FcmAsyncService;
import kr.inuappcenterportal.inuportal.domain.image.service.ImageService;
import kr.inuappcenterportal.inuportal.domain.member.model.Member;
import kr.inuappcenterportal.inuportal.domain.member.repository.BlockRepository;
import kr.inuappcenterportal.inuportal.domain.member.repository.FriendRepository;
import kr.inuappcenterportal.inuportal.domain.member.repository.MemberRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ChatRoomServiceReplyTest {

    @Mock private ChatRoomRepository chatRoomRepository;
    @Mock private ChatRoomMemberRepository chatRoomMemberRepository;
    @Mock private ChatMessageRepository chatMessageRepository;
    @Mock private MemberRepository memberRepository;
    @Mock private BlockRepository blockRepository;
    @Mock private ChatRedisService chatRedisService;
    @Mock private ImageService imageService;
    @Mock private FriendRepository friendRepository;
    @Mock private FcmAsyncService fcmAsyncService;
    @Mock private SimpMessagingTemplate messagingTemplate;
    @Mock private InuChatAiService inuChatAiService;

    private ChatRoomService chatRoomService;

    @BeforeEach
    void setUp() {
        chatRoomService = new ChatRoomService(
                chatRoomRepository,
                chatRoomMemberRepository,
                chatMessageRepository,
                memberRepository,
                blockRepository,
                chatRedisService,
                imageService,
                friendRepository,
                fcmAsyncService,
                messagingTemplate,
                new ObjectMapper(),
                inuChatAiService
        );
        ReflectionTestUtils.setField(chatRoomService, "salt", "test-salt-secret");
    }

    @Test
    @DisplayName("답장 전송 시 원본 메시지 스냅샷을 저장하고 브로드캐스트 DTO에 replyTo를 포함한다")
    void sendMessage_withReplyToMessageId_savesSnapshotAndBroadcasts() {
        Member sender = Member.builder().studentId("20260001").roles(List.of("ROLE_USER")).build();
        sender.updateNickName("작성자");
        ReflectionTestUtils.setField(sender, "id", 1L);

        ChatRoom room = ChatRoom.builder().title("방").maxCapacity(500).identityMode(ChatIdentityMode.NICKNAME).type(ChatRoomType.OPEN).creator(sender).build();
        ReflectionTestUtils.setField(room, "id", 10L);

        ChatRoomMember membership = ChatRoomMember.builder().chatRoom(room).member(sender).build();
        ReflectionTestUtils.setField(membership, "id", 100L);

        ChatMessage original = ChatMessage.builder().id(123L).chatRoom(room).sender(sender).senderNickname("원본유저").content("원본 메시지 내용").imageCount(0).build();

        when(memberRepository.findById(1L)).thenReturn(Optional.of(sender));
        when(chatRoomRepository.findById(10L)).thenReturn(Optional.of(room));
        when(chatRoomMemberRepository.findByChatRoomAndMember(room, sender)).thenReturn(Optional.of(membership));
        when(chatMessageRepository.findById(123L)).thenReturn(Optional.of(original));
        when(chatRedisService.getRoomUserIds(10L)).thenReturn(Set.of("1"));
        when(chatRoomMemberRepository.countByChatRoomAndStatus(room, kr.inuappcenterportal.inuportal.domain.chat.enums.ChatMemberStatus.JOINED)).thenReturn(1);

        ChatMessageRequestDto req = new ChatMessageRequestDto();
        ReflectionTestUtils.setField(req, "roomId", 10L);
        ReflectionTestUtils.setField(req, "content", "답장입니다");
        ReflectionTestUtils.setField(req, "isAnonymous", false);
        ReflectionTestUtils.setField(req, "replyToMessageId", 123L);

        chatRoomService.sendMessage(req, 1L);

        ArgumentCaptor<ChatMessage> msgCaptor = ArgumentCaptor.forClass(ChatMessage.class);
        verify(chatMessageRepository).saveAndFlush(msgCaptor.capture());
        assertThat(msgCaptor.getValue().getReplyToMessageId()).isEqualTo(123L);
        assertThat(msgCaptor.getValue().getReplyToSenderNickname()).isEqualTo("원본유저");
        assertThat(msgCaptor.getValue().getReplyToContent()).isEqualTo("원본 메시지 내용");

        ArgumentCaptor<ChatMessageResponseDto> dtoCaptor = ArgumentCaptor.forClass(ChatMessageResponseDto.class);
        verify(messagingTemplate).convertAndSend(eq("/sub/room/10"), dtoCaptor.capture());
        assertThat(dtoCaptor.getValue().getReplyTo()).isNotNull();
        assertThat(dtoCaptor.getValue().getReplyTo().getMessageId()).isEqualTo(123L);
    }
}
