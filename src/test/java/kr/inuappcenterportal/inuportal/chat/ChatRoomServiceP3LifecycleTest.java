package kr.inuappcenterportal.inuportal.chat;

import com.fasterxml.jackson.databind.ObjectMapper;
import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatMessage;
import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatRoom;
import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatRoomMember;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatIdentityMode;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatMemberStatus;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatRoomStatus;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatRoomType;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatMessageRepository;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatRoomMemberRepository;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatRoomRepository;
import kr.inuappcenterportal.inuportal.domain.chat.service.ChatRedisService;
import kr.inuappcenterportal.inuportal.domain.chat.service.ChatRoomService;
import kr.inuappcenterportal.inuportal.domain.chat.service.InuChatAiService;
import kr.inuappcenterportal.inuportal.domain.firebase.service.FcmAsyncService;
import kr.inuappcenterportal.inuportal.domain.image.service.ImageService;
import kr.inuappcenterportal.inuportal.domain.member.enums.RealNameSource;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ChatRoomServiceP3LifecycleTest {

    @Mock private ChatRoomRepository chatRoomRepository;
    @Mock private ChatRoomMemberRepository chatRoomMemberRepository;
    @Mock private ChatMessageRepository chatMessageRepository;
    @Mock private MemberRepository memberRepository;
    @Mock private FriendRepository friendRepository;
    @Mock private BlockRepository blockRepository;
    @Mock private SimpMessagingTemplate messagingTemplate;
    @Mock private ChatRedisService chatRedisService;
    @Mock private FcmAsyncService fcmAsyncService;
    @Mock private ImageService imageService;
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

    private Member memberWithId(Long id, String nickname, String realName) {
        Member m = Member.builder().studentId("2026000" + id).roles(List.of("ROLE_USER")).build();
        m.updateNickName(nickname);
        if (realName != null) {
            m.updateRealName(realName, RealNameSource.PORTAL_SCRAPE);
        }
        ReflectionTestUtils.setField(m, "id", id);
        return m;
    }

    private ChatRoom openRoom(Long id, Member creator, ChatIdentityMode mode, boolean isOfficial) {
        ChatRoom room = ChatRoom.builder()
                .title("테스트방")
                .maxCapacity(50)
                .identityMode(mode)
                .type(ChatRoomType.OPEN)
                .creator(creator)
                .isOfficial(isOfficial)
                .build();
        ReflectionTestUtils.setField(room, "id", id);
        return room;
    }

    private ChatRoomMember membership(Long id, ChatRoom room, Member member, String anonNickname) {
        ChatRoomMember crm = ChatRoomMember.builder()
                .chatRoom(room)
                .member(member)
                .build();
        if (anonNickname != null) {
            crm.assignAnonymousNickname(anonNickname);
        }
        ReflectionTestUtils.setField(crm, "id", id);
        return crm;
    }

    @Test
    @DisplayName("일반 익명 오픈채팅방 방장 퇴장 시 최선참에게 자동 위임되고 익명 닉네임으로 시스템 메시지가 발행된다")
    void leaveChatRoom_ownerLeavesAnonymousOpenRoom_delegatesAndBroadcastsSystemMessage() {
        Member owner = memberWithId(1L, "방장닉", "김방장");
        Member next = memberWithId(2L, "다음닉", "이선참");
        ChatRoom room = openRoom(10L, owner, ChatIdentityMode.ANONYMOUS, false);
        ChatRoomMember ownerM = membership(100L, room, owner, "익명1");
        ChatRoomMember nextM = membership(101L, room, next, "익명22");

        when(chatRoomRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(room));
        when(memberRepository.findById(1L)).thenReturn(Optional.of(owner));
        when(chatRoomMemberRepository.findByChatRoomAndMember(room, owner)).thenReturn(Optional.of(ownerM));
        when(chatRoomMemberRepository.findFirstByChatRoomAndStatusOrderByIdAsc(room, ChatMemberStatus.JOINED))
                .thenReturn(Optional.of(nextM));

        chatRoomService.leaveChatRoom(10L, 1L);

        assertThat(ownerM.getStatus()).isEqualTo(ChatMemberStatus.LEFT);
        assertThat(room.getCreator()).isEqualTo(next);
        assertThat(room.getStatus()).isEqualTo(ChatRoomStatus.ACTIVE);
        verify(chatRedisService).removeAllUserSessionsFromRoom(10L, 1L);
        verify(messagingTemplate).convertAndSend("/sub/room/10/read", "updated");

        ArgumentCaptor<ChatMessage> msgCaptor = ArgumentCaptor.forClass(ChatMessage.class);
        verify(chatMessageRepository).save(msgCaptor.capture());
        assertThat(msgCaptor.getValue().getSenderNickname()).isEqualTo("알림");
        assertThat(msgCaptor.getValue().getContent()).isEqualTo("방장이 나가서 익명22님이 새 방장이 되었어요.");
    }

    @Test
    @DisplayName("일반 실명 오픈채팅방 방장 퇴장 시 실명으로 승계 시스템 메시지가 발행된다")
    void leaveChatRoom_ownerLeavesRealNameOpenRoom_usesRealName() {
        Member owner = memberWithId(1L, "방장닉", "김방장");
        Member next = memberWithId(2L, "다음닉", "박실명");
        ChatRoom room = openRoom(11L, owner, ChatIdentityMode.REAL_NAME, false);
        ChatRoomMember ownerM = membership(100L, room, owner, null);
        ChatRoomMember nextM = membership(101L, room, next, null);

        when(chatRoomRepository.findByIdForUpdate(11L)).thenReturn(Optional.of(room));
        when(memberRepository.findById(1L)).thenReturn(Optional.of(owner));
        when(chatRoomMemberRepository.findByChatRoomAndMember(room, owner)).thenReturn(Optional.of(ownerM));
        when(chatRoomMemberRepository.findFirstByChatRoomAndStatusOrderByIdAsc(room, ChatMemberStatus.JOINED))
                .thenReturn(Optional.of(nextM));

        chatRoomService.leaveChatRoom(11L, 1L);

        ArgumentCaptor<ChatMessage> msgCaptor = ArgumentCaptor.forClass(ChatMessage.class);
        verify(chatMessageRepository).save(msgCaptor.capture());
        assertThat(msgCaptor.getValue().getContent()).isEqualTo("방장이 나가서 박실명님이 새 방장이 되었어요.");
    }

    @Test
    @DisplayName("일반 오픈채팅방 마지막 참여자가 나가면 방이 자동으로 CLOSED 된다")
    void leaveChatRoom_lastMemberLeavesOpenRoom_closesRoom() {
        Member owner = memberWithId(1L, "혼자닉", "혼자임");
        ChatRoom room = openRoom(12L, owner, ChatIdentityMode.NICKNAME, false);
        ChatRoomMember ownerM = membership(100L, room, owner, null);

        when(chatRoomRepository.findByIdForUpdate(12L)).thenReturn(Optional.of(room));
        when(memberRepository.findById(1L)).thenReturn(Optional.of(owner));
        when(chatRoomMemberRepository.findByChatRoomAndMember(room, owner)).thenReturn(Optional.of(ownerM));
        when(chatRoomMemberRepository.findFirstByChatRoomAndStatusOrderByIdAsc(room, ChatMemberStatus.JOINED))
                .thenReturn(Optional.empty());

        chatRoomService.leaveChatRoom(12L, 1L);

        assertThat(room.getStatus()).isEqualTo(ChatRoomStatus.CLOSED);
        verify(chatMessageRepository, never()).save(any());
        verify(messagingTemplate).convertAndSend("/sub/room/12/read", "updated");
    }

    @Test
    @DisplayName("공식 오픈채팅방은 방장이 나가거나 참여자가 0명이 되어도 위임·폐쇄되지 않는다")
    void leaveChatRoom_officialRoom_neverDelegatesOrCloses() {
        Member admin = memberWithId(1L, "운영자", "관리자");
        ChatRoom room = openRoom(13L, admin, ChatIdentityMode.REAL_NAME, true);
        ChatRoomMember adminM = membership(100L, room, admin, null);

        when(chatRoomRepository.findByIdForUpdate(13L)).thenReturn(Optional.of(room));
        when(memberRepository.findById(1L)).thenReturn(Optional.of(admin));
        when(chatRoomMemberRepository.findByChatRoomAndMember(room, admin)).thenReturn(Optional.of(adminM));

        chatRoomService.leaveChatRoom(13L, 1L);

        assertThat(room.getStatus()).isEqualTo(ChatRoomStatus.ACTIVE);
        assertThat(room.getCreator()).isEqualTo(admin);
        verify(chatMessageRepository, never()).save(any());
        verify(messagingTemplate).convertAndSend("/sub/room/13/read", "updated");
    }

    @Test
    @DisplayName("이미 LEFT 상태인 회원이 다시 나가도 멱등하게 처리된다")
    void leaveChatRoom_alreadyLeft_isIdempotent() {
        Member owner = memberWithId(1L, "나간닉", "나간사람");
        ChatRoom room = openRoom(14L, owner, ChatIdentityMode.NICKNAME, false);
        ChatRoomMember ownerM = membership(100L, room, owner, null);
        ownerM.leave();

        when(chatRoomRepository.findByIdForUpdate(14L)).thenReturn(Optional.of(room));
        when(memberRepository.findById(1L)).thenReturn(Optional.of(owner));
        when(chatRoomMemberRepository.findByChatRoomAndMember(room, owner)).thenReturn(Optional.of(ownerM));

        chatRoomService.leaveChatRoom(14L, 1L);

        verify(chatRedisService, never()).removeAllUserSessionsFromRoom(anyLong(), anyLong());
        verify(messagingTemplate, never()).convertAndSend(anyString(), eq("updated"));
    }

    @Test
    @DisplayName("회원 탈퇴 시 참여 중인 모든 방을 정리하며 방장 위임·빈 방 폐쇄·공식 방 유지 정책을 따른다")
    void leaveAllJoinedRoomsForWithdrawal_cleansAllRooms() {
        Member withdrawing = memberWithId(1L, "탈퇴자", "김탈퇴");
        Member next = memberWithId(2L, "후계자", "이승계");

        ChatRoom ownedRoom = openRoom(21L, withdrawing, ChatIdentityMode.NICKNAME, false);
        ChatRoom emptyRoom = openRoom(22L, withdrawing, ChatIdentityMode.NICKNAME, false);
        ChatRoom officialRoom = openRoom(23L, withdrawing, ChatIdentityMode.NICKNAME, true);

        ChatRoomMember m1 = membership(201L, ownedRoom, withdrawing, null);
        ChatRoomMember nextM1 = membership(202L, ownedRoom, next, null);
        ChatRoomMember m2 = membership(203L, emptyRoom, withdrawing, null);
        ChatRoomMember m3 = membership(204L, officialRoom, withdrawing, null);

        when(chatRoomMemberRepository.findAllByMemberIdAndStatusWithRoom(1L, ChatMemberStatus.JOINED))
                .thenReturn(List.of(m1, m2, m3));
        when(chatRoomRepository.findByIdForUpdate(21L)).thenReturn(Optional.of(ownedRoom));
        when(chatRoomRepository.findByIdForUpdate(22L)).thenReturn(Optional.of(emptyRoom));
        when(chatRoomRepository.findByIdForUpdate(23L)).thenReturn(Optional.of(officialRoom));
        when(chatRoomMemberRepository.findFirstByChatRoomAndStatusOrderByIdAsc(ownedRoom, ChatMemberStatus.JOINED))
                .thenReturn(Optional.of(nextM1));
        when(chatRoomMemberRepository.findFirstByChatRoomAndStatusOrderByIdAsc(emptyRoom, ChatMemberStatus.JOINED))
                .thenReturn(Optional.empty());

        chatRoomService.leaveAllJoinedRoomsForWithdrawal(1L);

        assertThat(m1.getStatus()).isEqualTo(ChatMemberStatus.LEFT);
        assertThat(ownedRoom.getCreator()).isEqualTo(next);
        assertThat(ownedRoom.getStatus()).isEqualTo(ChatRoomStatus.ACTIVE);

        assertThat(m2.getStatus()).isEqualTo(ChatMemberStatus.LEFT);
        assertThat(emptyRoom.getStatus()).isEqualTo(ChatRoomStatus.CLOSED);

        assertThat(m3.getStatus()).isEqualTo(ChatMemberStatus.LEFT);
        assertThat(officialRoom.getStatus()).isEqualTo(ChatRoomStatus.ACTIVE);
        assertThat(officialRoom.getCreator()).isEqualTo(withdrawing);
    }
}
