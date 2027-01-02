package kr.inuappcenterportal.inuportal.domain.chat.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatMessage;
import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatRoom;
import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatRoomMember;
import kr.inuappcenterportal.inuportal.domain.chat.dto.ChatMessageRequestDto;
import kr.inuappcenterportal.inuportal.domain.chat.dto.ChatMessageResponseDto;
import kr.inuappcenterportal.inuportal.domain.chat.dto.ChatRoomResponseDto;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatMemberStatus;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatRoomType;
import kr.inuappcenterportal.inuportal.domain.chat.enums.MessageType;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatMessageRepository;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatRoomMemberRepository;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatRoomRepository;
import kr.inuappcenterportal.inuportal.domain.firebase.dto.ChatPushPayload;
import kr.inuappcenterportal.inuportal.domain.firebase.service.FcmAsyncService;
import kr.inuappcenterportal.inuportal.domain.image.service.ImageService;
import kr.inuappcenterportal.inuportal.domain.member.enums.FriendStatus;
import kr.inuappcenterportal.inuportal.domain.member.model.Friend;
import kr.inuappcenterportal.inuportal.domain.member.model.Member;
import kr.inuappcenterportal.inuportal.domain.member.repository.BlockRepository;
import kr.inuappcenterportal.inuportal.domain.member.repository.FriendRepository;
import kr.inuappcenterportal.inuportal.domain.member.repository.MemberRepository;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyErrorCode;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.simp.SimpMessageSendingOperations;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ChatRoomServiceP0SecurityTest {

    @Mock
    private ChatRoomRepository chatRoomRepository;
    @Mock
    private ChatRoomMemberRepository chatRoomMemberRepository;
    @Mock
    private ChatMessageRepository chatMessageRepository;
    @Mock
    private MemberRepository memberRepository;
    @Mock
    private BlockRepository blockRepository;
    @Mock
    private ChatRedisService chatRedisService;
    @Mock
    private ImageService imageService;
    @Mock
    private FriendRepository friendRepository;
    @Mock
    private FcmAsyncService fcmAsyncService;
    @Mock
    private SimpMessageSendingOperations messagingTemplate;
    @Mock
    private InuChatAiService inuChatAiService;

    @InjectMocks
    private ChatRoomService chatRoomService;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(chatRoomService, "salt", "test-secret-salt-value-123456");
        ReflectionTestUtils.setField(chatRoomService, "objectMapper", new ObjectMapper());
        ReflectionTestUtils.setField(chatRoomService, "chatImagePath", "/tmp/chat");
        ReflectionTestUtils.setField(chatRoomService, "imagePath", "/tmp/img");
    }

    private Member member(long id, String studentId, String nickname) {
        Member m = Member.builder().studentId(studentId).roles(List.of("ROLE_USER")).build();
        ReflectionTestUtils.setField(m, "id", id);
        m.updateNickName(nickname);
        return m;
    }

    private ChatRoom room(long id, ChatRoomType type, boolean anonymous, int maxCapacity, Member creator) {
        ChatRoom r = ChatRoom.builder()
                .title("테스트방")
                .maxCapacity(maxCapacity)
                .isAnonymous(anonymous)
                .type(type)
                .creator(creator)
                .isOfficial(false)
                .build();
        ReflectionTestUtils.setField(r, "id", id);
        return r;
    }

    private ChatRoomMember membership(long id, ChatRoom room, Member member, ChatMemberStatus status, Long lastReadId) {
        ChatRoomMember cm = ChatRoomMember.builder().chatRoom(room).member(member).build();
        ReflectionTestUtils.setField(cm, "id", id);
        if (status == ChatMemberStatus.LEFT) {
            cm.leave();
        } else if (status == ChatMemberStatus.KICKED) {
            cm.kick();
        }
        if (lastReadId != null) {
            ReflectionTestUtils.setField(cm, "lastReadMessageId", lastReadId);
        }
        return cm;
    }

    private ChatMessageRequestDto messageRequest(Long roomId, String content, MessageType type, String extraData) {
        ChatMessageRequestDto dto = new ChatMessageRequestDto();
        ReflectionTestUtils.setField(dto, "roomId", roomId);
        ReflectionTestUtils.setField(dto, "content", content);
        ReflectionTestUtils.setField(dto, "messageType", type);
        ReflectionTestUtils.setField(dto, "extraData", extraData);
        ReflectionTestUtils.setField(dto, "imageCount", 0);
        return dto;
    }

    @Test
    @DisplayName("같은 memberId라도 방(roomId)이 다르면 senderHash가 다르다 (익명 역추적 방지)")
    void getSenderHash_scopedPerRoom() {
        String hashRoom1 = chatRoomService.getSenderHash(1L, 42L);
        String hashRoom2 = chatRoomService.getSenderHash(2L, 42L);
        String hashRoom1Again = chatRoomService.getSenderHash(1L, 42L);

        assertThat(hashRoom1).isNotBlank();
        assertThat(hashRoom1).isEqualTo(hashRoom1Again);
        assertThat(hashRoom1).isNotEqualTo(hashRoom2);
    }

    @Test
    @DisplayName("LEFT 또는 KICKED 멤버는 메시지 전송이 차단된다")
    void sendMessage_leftOrKickedMemberRejected() {
        Member owner = member(1L, "202000001", "방장");
        Member leftUser = member(2L, "202000002", "나간사람");
        Member kickedUser = member(3L, "202000003", "강퇴사람");
        ChatRoom r = room(10L, ChatRoomType.OPEN, false, 10, owner);

        when(memberRepository.findById(2L)).thenReturn(Optional.of(leftUser));
        when(memberRepository.findById(3L)).thenReturn(Optional.of(kickedUser));
        when(chatRoomRepository.findById(10L)).thenReturn(Optional.of(r));
        when(chatRoomMemberRepository.findByChatRoomAndMember(r, leftUser))
                .thenReturn(Optional.of(membership(20L, r, leftUser, ChatMemberStatus.LEFT, 0L)));
        when(chatRoomMemberRepository.findByChatRoomAndMember(r, kickedUser))
                .thenReturn(Optional.of(membership(21L, r, kickedUser, ChatMemberStatus.KICKED, 0L)));

        assertThatThrownBy(() -> chatRoomService.sendMessage(messageRequest(10L, "hi", MessageType.TEXT, null), 2L))
                .isInstanceOf(MyException.class)
                .extracting(e -> ((MyException) e).getErrorCode())
                .isEqualTo(MyErrorCode.NOT_CHATROOM_MEMBER);

        assertThatThrownBy(() -> chatRoomService.sendMessage(messageRequest(10L, "hi", MessageType.TEXT, null), 3L))
                .isInstanceOf(MyException.class)
                .extracting(e -> ((MyException) e).getErrorCode())
                .isEqualTo(MyErrorCode.NOT_CHATROOM_MEMBER);

        verify(chatMessageRepository, never()).save(any());
    }

    @Test
    @DisplayName("CLOSED 방에는 메시지 전송이 차단된다")
    void sendMessage_closedRoomRejected() {
        Member owner = member(1L, "202000001", "방장");
        ChatRoom r = room(10L, ChatRoomType.OPEN, false, 10, owner);
        r.close();

        when(memberRepository.findById(1L)).thenReturn(Optional.of(owner));
        when(chatRoomRepository.findById(10L)).thenReturn(Optional.of(r));

        assertThatThrownBy(() -> chatRoomService.sendMessage(messageRequest(10L, "hi", MessageType.TEXT, null), 1L))
                .isInstanceOf(MyException.class)
                .extracting(e -> ((MyException) e).getErrorCode())
                .isEqualTo(MyErrorCode.CHATROOM_CLOSED);

        verify(chatMessageRepository, never()).save(any());
    }

    @Test
    @DisplayName("LEFT/KICKED 멤버는 이미지 메시지 전송, 방 진입, 알림 토글, 이전 메시지 조회, 메시지 상세 조회가 모두 차단된다")
    void nonJoinedMember_blockedAcrossOperations() {
        Member owner = member(1L, "202000001", "방장");
        Member kicked = member(3L, "202000003", "강퇴자");
        ChatRoom r = room(10L, ChatRoomType.OPEN, false, 10, owner);
        ChatRoomMember kickedMembership = membership(30L, r, kicked, ChatMemberStatus.KICKED, 0L);

        when(memberRepository.findById(3L)).thenReturn(Optional.of(kicked));
        when(chatRoomRepository.findById(10L)).thenReturn(Optional.of(r));
        when(chatRoomMemberRepository.findByChatRoomAndMember(r, kicked)).thenReturn(Optional.of(kickedMembership));

        MockMultipartFile file = new MockMultipartFile("images", "a.png", "image/png", new byte[]{1});

        assertThatThrownBy(() -> chatRoomService.sendMessageWithImages(
                messageRequest(10L, "img", MessageType.IMAGE, null), List.of(file), 3L))
                .isInstanceOf(MyException.class)
                .extracting(e -> ((MyException) e).getErrorCode())
                .isEqualTo(MyErrorCode.NOT_CHATROOM_MEMBER);

        assertThatThrownBy(() -> chatRoomService.getChatRoomMessages(10L, 3L))
                .isInstanceOf(MyException.class)
                .extracting(e -> ((MyException) e).getErrorCode())
                .isEqualTo(MyErrorCode.NOT_CHATROOM_MEMBER);

        assertThatThrownBy(() -> chatRoomService.getOlderMessages(10L, 3L, 100L))
                .isInstanceOf(MyException.class)
                .extracting(e -> ((MyException) e).getErrorCode())
                .isEqualTo(MyErrorCode.NOT_CHATROOM_MEMBER);

        assertThatThrownBy(() -> chatRoomService.enterChatRoom(10L, 3L))
                .isInstanceOf(MyException.class)
                .extracting(e -> ((MyException) e).getErrorCode())
                .isEqualTo(MyErrorCode.NOT_CHATROOM_MEMBER);

        assertThatThrownBy(() -> chatRoomService.toggleRoomPush(10L, 3L))
                .isInstanceOf(MyException.class)
                .extracting(e -> ((MyException) e).getErrorCode())
                .isEqualTo(MyErrorCode.NOT_CHATROOM_MEMBER);

        verify(chatRedisService, never()).addUserToRoom(anyLong(), anyLong());
    }

    @Test
    @DisplayName("비참여자는 참여자 목록 조회가 차단된다")
    void getParticipants_nonMemberRejected() {
        Member owner = member(1L, "202000001", "방장");
        Member outsider = member(9L, "202000009", "외부인");
        ChatRoom r = room(10L, ChatRoomType.PERSONAL, false, 10, owner);

        when(chatRoomRepository.findById(10L)).thenReturn(Optional.of(r));
        when(memberRepository.findById(9L)).thenReturn(Optional.of(outsider));
        when(chatRoomMemberRepository.findByChatRoomAndMember(r, outsider)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> chatRoomService.getParticipants(10L, 9L))
                .isInstanceOf(MyException.class)
                .extracting(e -> ((MyException) e).getErrorCode())
                .isEqualTo(MyErrorCode.NOT_CHATROOM_MEMBER);
    }

    @Test
    @DisplayName("sendMessage는 즉시 DB에 저장하며 extraData가 2000자를 초과하면 TEXT + null로 저장한다")
    void sendMessage_savesImmediatelyAndGuardsLongExtraData() {
        Member sender = member(1L, "202000001", "발신자");
        ChatRoom r = room(10L, ChatRoomType.OPEN, false, 100, sender);
        ChatRoomMember cm = membership(100L, r, sender, ChatMemberStatus.JOINED, 0L);

        when(memberRepository.findById(1L)).thenReturn(Optional.of(sender));
        when(chatRoomRepository.findById(10L)).thenReturn(Optional.of(r));
        when(chatRoomMemberRepository.findByChatRoomAndMember(r, sender)).thenReturn(Optional.of(cm));
        when(chatRoomMemberRepository.findAllByChatRoomAndStatus(r, ChatMemberStatus.JOINED)).thenReturn(List.of(cm));
        when(chatRedisService.getRoomUserIds(10L)).thenReturn(Set.of("1"));
        when(chatRoomMemberRepository.countByChatRoomAndStatus(r, ChatMemberStatus.JOINED)).thenReturn(1);

        String tooLongExtra = "x".repeat(2001);
        chatRoomService.sendMessage(messageRequest(10L, "안녕", MessageType.TIMETABLE_SHARE, tooLongExtra), 1L);

        ArgumentCaptor<ChatMessage> captor = ArgumentCaptor.forClass(ChatMessage.class);
        verify(chatMessageRepository, times(1)).saveAndFlush(captor.capture());
        ChatMessage saved = captor.getValue();
        assertThat(saved.getMessageType()).isEqualTo(MessageType.TEXT);
        assertThat(saved.getExtraData()).isNull();
        verifyNoInteractions(friendRepository); // OPEN 방에서는 친구 테이블 미조회
    }

    @Test
    @DisplayName("PERSONAL 방 알림 발송 시 친구 별칭은 일괄 쿼리 1회만 호출한다")
    void sendMessage_personalRoom_batchesFriendAliasQueryOnce() {
        Member sender = member(1L, "202000001", "나");
        Member receiver1 = member(2L, "202000002", "상대1");
        Member receiver2 = member(3L, "202000003", "상대2");
        ChatRoom r = room(10L, ChatRoomType.PERSONAL, false, 10, sender);
        ChatRoomMember cm1 = membership(11L, r, sender, ChatMemberStatus.JOINED, 0L);
        ChatRoomMember cm2 = membership(12L, r, receiver1, ChatMemberStatus.JOINED, 0L);
        ChatRoomMember cm3 = membership(13L, r, receiver2, ChatMemberStatus.JOINED, 0L);

        Friend f = Friend.builder().requester(receiver1).receiver(sender).status(FriendStatus.ACCEPTED).build();
        f.updateAlias(2L, "내친구");

        when(memberRepository.findById(1L)).thenReturn(Optional.of(sender));
        when(chatRoomRepository.findById(10L)).thenReturn(Optional.of(r));
        when(chatRoomMemberRepository.findByChatRoomAndMember(r, sender)).thenReturn(Optional.of(cm1));
        when(chatRoomMemberRepository.findAllByChatRoomAndStatus(r, ChatMemberStatus.JOINED))
                .thenReturn(List.of(cm1, cm2, cm3));
        when(chatRedisService.getRoomUserIds(10L)).thenReturn(Set.of("1"));
        when(chatRoomMemberRepository.countByChatRoomAndStatus(r, ChatMemberStatus.JOINED)).thenReturn(3);
        when(friendRepository.findFriendshipsWithTargets(eq(1L), anyList(), eq(FriendStatus.ACCEPTED)))
                .thenReturn(List.of(f));

        chatRoomService.sendMessage(messageRequest(10L, "안녕", MessageType.TEXT, null), 1L);

        verify(friendRepository, times(1))
                .findFriendshipsWithTargets(eq(1L), anyList(), eq(FriendStatus.ACCEPTED));
        verify(friendRepository, never()).findByRequesterAndReceiver(any(), any());
        ArgumentCaptor<ChatPushPayload> payloads = ArgumentCaptor.forClass(ChatPushPayload.class);
        verify(fcmAsyncService, times(2)).sendAsyncChatNotification(anyList(), payloads.capture());
        assertThat(payloads.getAllValues()).extracting(ChatPushPayload::chatRoomId).containsOnly(10L);
        // 별칭을 등록한 상대1에게는 별칭, 상대2에게는 닉네임이 보인다
        assertThat(payloads.getAllValues()).extracting(ChatPushPayload::senderName)
                .containsExactlyInAnyOrder("내친구", "나");
    }

    @Test
    @DisplayName("getOlderMessages의 투 포인터 unreadCount 계산이 경계값(null, 0, 동일, 초과)에서 정확하다")
    void getOlderMessages_twoPointerUnreadCountAccuracy() {
        Member m1 = member(1L, "202000001", "A");
        Member m2 = member(2L, "202000002", "B");
        ChatRoom r = room(10L, ChatRoomType.OPEN, true, 100, m1);
        ChatRoomMember cm1 = membership(11L, r, m1, ChatMemberStatus.JOINED, 200L);
        ChatRoomMember cm2 = membership(12L, r, m2, ChatMemberStatus.JOINED, 100L);

        LocalDateTime now = LocalDateTime.now();
        // DB에서 내림차순으로 반환됨
        ChatMessage msg300 = ChatMessage.builder().id(300L).chatRoom(r).sender(m1).content("m3").senderNickname("익명1").createDate(now).build();
        ChatMessage msg200 = ChatMessage.builder().id(200L).chatRoom(r).sender(m1).content("m2").senderNickname("익명1").createDate(now.minusSeconds(1)).build();
        ChatMessage msg100 = ChatMessage.builder().id(100L).chatRoom(r).sender(m2).content("m1").senderNickname("익명2").createDate(now.minusSeconds(2)).build();

        when(chatRoomRepository.findById(10L)).thenReturn(Optional.of(r));
        when(memberRepository.findById(1L)).thenReturn(Optional.of(m1));
        when(chatRoomMemberRepository.findByChatRoomAndMember(r, m1)).thenReturn(Optional.of(cm1));
        when(chatMessageRepository.findTop50ByChatRoomAndIdLessThanOrderByIdDesc(r, 999L))
                .thenReturn(List.of(msg300, msg200, msg100));
        // 정렬된 lastReadMessageId (null -> 0L 포함)
        when(chatRoomMemberRepository.findSortedLastReadMessageIdsByChatRoomAndStatus(r, ChatMemberStatus.JOINED))
                .thenReturn(java.util.Arrays.asList(null, 0L, 100L, 200L, 350L));
        when(blockRepository.findAllByBlocker(m1)).thenReturn(List.of());
        when(chatRoomMemberRepository.findAllByChatRoom(r)).thenReturn(List.of(cm1, cm2));

        List<ChatMessageResponseDto> result = chatRoomService.getOlderMessages(10L, 1L, 999L);

        assertThat(result).hasSize(3);
        // 오름차순 반환 검증
        assertThat(result.get(0).getMessageId()).isEqualTo(100L);
        assertThat(result.get(0).getUnreadCount()).isEqualTo(2); // null(0), 0 < 100
        assertThat(result.get(1).getMessageId()).isEqualTo(200L);
        assertThat(result.get(1).getUnreadCount()).isEqualTo(3); // null(0), 0, 100 < 200
        assertThat(result.get(2).getMessageId()).isEqualTo(300L);
        assertThat(result.get(2).getUnreadCount()).isEqualTo(4); // null(0), 0, 100, 200 < 300
    }

    @Test
    @DisplayName("getChatRoomMessages의 투 포인터 unreadCount 계산 및 빈 캐시 시 DB 조회가 정상 동작한다")
    void getChatRoomMessages_twoPointerAndNoMemberLookupPerMessage() {
        Member m1 = member(1L, "202000001", "A");
        ChatRoom r = room(10L, ChatRoomType.OPEN, false, 100, m1);
        ChatRoomMember cm1 = membership(11L, r, m1, ChatMemberStatus.JOINED, 100L);

        LocalDateTime now = LocalDateTime.now();
        ChatMessage msg150 = ChatMessage.builder().id(150L).chatRoom(r).sender(m1).content("m2").senderNickname("A").createDate(now).build();
        ChatMessage msg100 = ChatMessage.builder().id(100L).chatRoom(r).sender(m1).content("m1").senderNickname("A").createDate(now.minusSeconds(1)).build();

        when(chatRoomRepository.findById(10L)).thenReturn(Optional.of(r));
        when(memberRepository.findById(1L)).thenReturn(Optional.of(m1));
        when(chatRoomMemberRepository.findByChatRoomAndMember(r, m1)).thenReturn(Optional.of(cm1));
        when(chatRoomMemberRepository.findAllByChatRoom(r)).thenReturn(List.of(cm1));
        when(chatRedisService.getRecentMessages(10L)).thenReturn(List.of());
        when(chatMessageRepository.findTop50ByChatRoomOrderByCreateDateDesc(r)).thenReturn(List.of(msg150, msg100));
        when(blockRepository.findAllByBlocker(m1)).thenReturn(List.of());
        when(chatRoomMemberRepository.findSortedLastReadMessageIdsByChatRoomAndStatus(r, ChatMemberStatus.JOINED))
                .thenReturn(List.of(100L, 150L));
        when(friendRepository.findAllByRequesterAndStatus(m1, FriendStatus.ACCEPTED)).thenReturn(List.of());
        when(friendRepository.findAllByReceiverAndStatus(m1, FriendStatus.ACCEPTED)).thenReturn(List.of());

        ChatRoomResponseDto response = chatRoomService.getChatRoomMessages(10L, 1L);

        assertThat(response.getMessages()).hasSize(2);
        assertThat(response.getMessages().get(0).getMessageId()).isEqualTo(100L);
        assertThat(response.getMessages().get(0).getUnreadCount()).isEqualTo(0);
        assertThat(response.getMessages().get(1).getMessageId()).isEqualTo(150L);
        assertThat(response.getMessages().get(1).getUnreadCount()).isEqualTo(1);
        assertThat(response.getMyHash()).isEqualTo(chatRoomService.getSenderHash(10L, 1L));
        // convertToDto 내부에서 findByChatRoomAndMember를 메시지마다 다시 부르지 않음 (requireJoinedMember 1회만)
        verify(chatRoomMemberRepository, times(1)).findByChatRoomAndMember(r, m1);
    }

    @Test
    @DisplayName("joinChatRoom은 LEFT 재입장 시에도 정원이 가득 차면 CHATROOM_FULL을 던진다")
    void joinChatRoom_leftRejoinChecksMaxCapacity() {
        Member owner = member(1L, "202000001", "방장");
        Member returning = member(2L, "202000002", "복귀자");
        ChatRoom r = room(10L, ChatRoomType.OPEN, false, 2, owner);
        ChatRoomMember leftMembership = membership(20L, r, returning, ChatMemberStatus.LEFT, 0L);

        when(chatRoomRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(r));
        when(memberRepository.findById(2L)).thenReturn(Optional.of(returning));
        when(chatRoomMemberRepository.findByChatRoomAndMember(r, returning)).thenReturn(Optional.of(leftMembership));
        when(chatRoomMemberRepository.countByChatRoomAndStatus(r, ChatMemberStatus.JOINED)).thenReturn(2);

        assertThatThrownBy(() -> chatRoomService.joinChatRoom(10L, 2L))
                .isInstanceOf(MyException.class)
                .extracting(e -> ((MyException) e).getErrorCode())
                .isEqualTo(MyErrorCode.CHATROOM_FULL);

        assertThat(leftMembership.getStatus()).isEqualTo(ChatMemberStatus.LEFT);
    }
}
