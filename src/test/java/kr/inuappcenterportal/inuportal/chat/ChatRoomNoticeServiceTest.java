package kr.inuappcenterportal.inuportal.chat;

import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatMessage;
import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatRoom;
import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatRoomMember;
import kr.inuappcenterportal.inuportal.domain.chat.dto.ChatPinnedNoticeDto;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatIdentityMode;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatRoomType;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatMessageRepository;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatRoomMemberRepository;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatRoomRepository;
import kr.inuappcenterportal.inuportal.domain.chat.service.ChatRoomNoticeService;
import kr.inuappcenterportal.inuportal.domain.chat.service.ChatRoomService;
import kr.inuappcenterportal.inuportal.domain.member.model.Member;
import kr.inuappcenterportal.inuportal.domain.member.repository.MemberRepository;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyErrorCode;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ChatRoomNoticeServiceTest {

    @Mock private ChatRoomRepository chatRoomRepository;
    @Mock private ChatRoomMemberRepository chatRoomMemberRepository;
    @Mock private ChatMessageRepository chatMessageRepository;
    @Mock private MemberRepository memberRepository;
    @Mock private ChatRoomService chatRoomService;

    private ChatRoomNoticeService noticeService;

    @BeforeEach
    void setUp() {
        noticeService = new ChatRoomNoticeService(
                chatRoomRepository,
                chatRoomMemberRepository,
                chatMessageRepository,
                memberRepository,
                chatRoomService
        );
    }

    private Member member(Long id, String nickname, List<String> roles) {
        Member m = Member.builder().studentId("2026000" + id).roles(roles).build();
        m.updateNickName(nickname);
        ReflectionTestUtils.setField(m, "id", id);
        return m;
    }

    @Test
    @DisplayName("오픈채팅방 방장은 메시지를 공지로 고정하고 시스템 메시지를 발행할 수 있다")
    void pinNotice_openRoomOwner_succeeds() {
        Member owner = member(1L, "방장", List.of("ROLE_USER"));
        ChatRoom room = ChatRoom.builder().title("오픈방").maxCapacity(500).identityMode(ChatIdentityMode.NICKNAME).type(ChatRoomType.OPEN).creator(owner).build();
        ReflectionTestUtils.setField(room, "id", 10L);
        ChatRoomMember ownerM = ChatRoomMember.builder().chatRoom(room).member(owner).build();
        ReflectionTestUtils.setField(ownerM, "id", 100L);
        ChatMessage msg = ChatMessage.builder().id(999L).chatRoom(room).sender(owner).senderNickname("방장").content("오늘 6시 모임").imageCount(0).build();

        when(chatRoomRepository.findById(10L)).thenReturn(Optional.of(room));
        when(memberRepository.findById(1L)).thenReturn(Optional.of(owner));
        when(chatRoomMemberRepository.findByChatRoomAndMember(room, owner)).thenReturn(Optional.of(ownerM));
        when(chatMessageRepository.findById(999L)).thenReturn(Optional.of(msg));
        when(chatRoomService.resolveDisplayNameForMember(room, owner, ownerM)).thenReturn("방장");

        ChatPinnedNoticeDto dto = noticeService.pinNotice(10L, 999L, 1L);

        assertThat(dto.getMessageId()).isEqualTo(999L);
        assertThat(dto.getContent()).isEqualTo("오늘 6시 모임");
        assertThat(room.getPinnedMessageId()).isEqualTo(999L);
        verify(chatRoomService).saveAndBroadcastSystemMessage(room, owner, 100L, "방장님이 공지를 등록했어요.");
        verify(chatRoomService).broadcastReadUpdate(10L);
    }

    @Test
    @DisplayName("오픈채팅방 일반 참여자는 공지를 등록할 수 없다")
    void pinNotice_openRoomNonOwner_throwsForbidden() {
        Member owner = member(1L, "방장", List.of("ROLE_USER"));
        Member user = member(2L, "일반", List.of("ROLE_USER"));
        ChatRoom room = ChatRoom.builder().title("오픈방").maxCapacity(500).identityMode(ChatIdentityMode.NICKNAME).type(ChatRoomType.OPEN).creator(owner).build();
        ReflectionTestUtils.setField(room, "id", 10L);
        ChatRoomMember userM = ChatRoomMember.builder().chatRoom(room).member(user).build();

        when(chatRoomRepository.findById(10L)).thenReturn(Optional.of(room));
        when(memberRepository.findById(2L)).thenReturn(Optional.of(user));
        when(chatRoomMemberRepository.findByChatRoomAndMember(room, user)).thenReturn(Optional.of(userM));

        assertThatThrownBy(() -> noticeService.pinNotice(10L, 999L, 2L))
                .isInstanceOf(MyException.class)
                .extracting("errorCode")
                .isEqualTo(MyErrorCode.NOT_CHATROOM_OWNER);
    }

    @Test
    @DisplayName("공지 해제 시 pinned 필드를 비우고 읽음 업데이트를 브로드캐스트한다")
    void clearNotice_clearsPinnedFields() {
        Member user = member(1L, "참여자", List.of("ROLE_USER"));
        ChatRoom room = ChatRoom.builder().title("개인방").maxCapacity(10).type(ChatRoomType.PERSONAL).creator(user).build();
        ReflectionTestUtils.setField(room, "id", 11L);
        room.pinNotice(123L, "기존 공지", "참여자", java.time.LocalDateTime.now());
        ChatRoomMember m = ChatRoomMember.builder().chatRoom(room).member(user).build();

        when(chatRoomRepository.findById(11L)).thenReturn(Optional.of(room));
        when(memberRepository.findById(1L)).thenReturn(Optional.of(user));
        when(chatRoomMemberRepository.findByChatRoomAndMember(room, user)).thenReturn(Optional.of(m));

        noticeService.clearNotice(11L, 1L);

        assertThat(room.getPinnedMessageId()).isNull();
        verify(chatRoomService).broadcastReadUpdate(11L);
    }
}
