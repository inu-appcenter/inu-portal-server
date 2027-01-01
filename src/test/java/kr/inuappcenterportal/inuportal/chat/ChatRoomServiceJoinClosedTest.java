package kr.inuappcenterportal.inuportal.chat;

import com.fasterxml.jackson.databind.ObjectMapper;
import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatRoom;
import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatRoomMember;
import kr.inuappcenterportal.inuportal.domain.chat.dto.ChatRoomCreateRequestDto;
import kr.inuappcenterportal.inuportal.domain.chat.dto.ChatRoomResponseDto;
import kr.inuappcenterportal.inuportal.domain.chat.dto.ChatRoomUpdateRequestDto;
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
import kr.inuappcenterportal.inuportal.global.exception.ex.MyErrorCode;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ChatRoomServiceJoinClosedTest {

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

    private Member memberWithId(Long id, String nickname) {
        Member m = Member.builder().studentId("2026000" + id).roles(List.of("ROLE_USER")).build();
        m.updateNickName(nickname);
        ReflectionTestUtils.setField(m, "id", id);
        return m;
    }

    private ChatRoom openRoom(Long id, Member creator, int maxCapacity) {
        ChatRoom room = ChatRoom.builder()
                .title("오픈방")
                .maxCapacity(maxCapacity)
                .identityMode(ChatIdentityMode.NICKNAME)
                .type(ChatRoomType.OPEN)
                .creator(creator)
                .isOfficial(false)
                .build();
        ReflectionTestUtils.setField(room, "id", id);
        return room;
    }

    @Test
    @DisplayName("오픈채팅 생성 시 maxCapacity를 생략하거나 2 미만으로 보내면 기본값 500이 적용된다")
    void createChatRoom_defaultsMaxCapacityTo500() {
        Member creator = memberWithId(1L, "방장");
        when(memberRepository.findById(1L)).thenReturn(Optional.of(creator));
        when(chatRoomRepository.save(any(ChatRoom.class))).thenAnswer(inv -> {
            ChatRoom r = inv.getArgument(0);
            ReflectionTestUtils.setField(r, "id", 10L);
            return r;
        });

        ChatRoomCreateRequestDto req = new ChatRoomCreateRequestDto();
        ReflectionTestUtils.setField(req, "title", "기본 정원 테스트");
        ReflectionTestUtils.setField(req, "type", ChatRoomType.OPEN);
        ReflectionTestUtils.setField(req, "identityMode", ChatIdentityMode.NICKNAME);
        ReflectionTestUtils.setField(req, "maxCapacity", null);

        ChatRoomResponseDto res = chatRoomService.createChatRoom(req, null, 1L);

        assertThat(res.getMaxCapacity()).isEqualTo(500);
        assertThat(res.isJoinClosed()).isFalse();
    }

    @Test
    @DisplayName("updateRoomInfo는 maxCapacity 없이도 joinClosed와 제목을 수정하고 기존 썸네일을 유지한다")
    void updateRoomInfo_updatesJoinClosedAndPreservesThumbnail() {
        Member owner = memberWithId(1L, "방장");
        ChatRoom room = openRoom(10L, owner, 500);
        room.updateInfo("기존제목", "기존설명", "/images/thumb.png", 500);

        when(chatRoomRepository.findById(10L)).thenReturn(Optional.of(room));
        when(memberRepository.findById(1L)).thenReturn(Optional.of(owner));
        when(chatRoomMemberRepository.countByChatRoomAndStatus(room, kr.inuappcenterportal.inuportal.domain.chat.enums.ChatMemberStatus.JOINED))
                .thenReturn(2);

        ChatRoomUpdateRequestDto req = new ChatRoomUpdateRequestDto();
        ReflectionTestUtils.setField(req, "title", "수정된 제목");
        ReflectionTestUtils.setField(req, "description", "수정된 설명");
        ReflectionTestUtils.setField(req, "maxCapacity", null);
        ReflectionTestUtils.setField(req, "joinClosed", true);

        chatRoomService.updateRoomInfo(10L, req, null, 1L);

        assertThat(room.getTitle()).isEqualTo("수정된 제목");
        assertThat(room.getMaxCapacity()).isEqualTo(500);
        assertThat(room.getThumbnailUrl()).isEqualTo("/images/thumb.png");
        assertThat(room.isJoinClosed()).isTrue();
        verify(messagingTemplate).convertAndSend("/sub/room/10/read", "updated");
    }

    @Test
    @DisplayName("모집 마감된 방은 신규 및 LEFT 사용자의 입장을 차단하고 기존 JOINED 참여자는 허용한다")
    void joinChatRoom_blocksNewAndLeftWhenJoinClosed_allowsJoined() {
        Member owner = memberWithId(1L, "방장");
        Member newcomer = memberWithId(2L, "신규");
        Member leftUser = memberWithId(3L, "퇴장자");
        ChatRoom room = openRoom(10L, owner, 500);
        room.updateJoinClosed(true);

        ChatRoomMember ownerMember = ChatRoomMember.builder().chatRoom(room).member(owner).build();
        ChatRoomMember leftMember = ChatRoomMember.builder().chatRoom(room).member(leftUser).build();
        leftMember.leave();

        when(chatRoomRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(room));
        when(memberRepository.findById(1L)).thenReturn(Optional.of(owner));
        when(memberRepository.findById(2L)).thenReturn(Optional.of(newcomer));
        when(memberRepository.findById(3L)).thenReturn(Optional.of(leftUser));
        when(chatRoomMemberRepository.findByChatRoomAndMember(room, owner)).thenReturn(Optional.of(ownerMember));
        when(chatRoomMemberRepository.findByChatRoomAndMember(room, newcomer)).thenReturn(Optional.empty());
        when(chatRoomMemberRepository.findByChatRoomAndMember(room, leftUser)).thenReturn(Optional.of(leftMember));

        // 신규 차단
        assertThatThrownBy(() -> chatRoomService.joinChatRoom(10L, 2L))
                .isInstanceOf(MyException.class)
                .extracting("errorCode")
                .isEqualTo(MyErrorCode.CHATROOM_JOIN_CLOSED);

        // LEFT 재입장 차단
        assertThatThrownBy(() -> chatRoomService.joinChatRoom(10L, 3L))
                .isInstanceOf(MyException.class)
                .extracting("errorCode")
                .isEqualTo(MyErrorCode.CHATROOM_JOIN_CLOSED);

        // 기존 JOINED 허용
        ChatRoomResponseDto res = chatRoomService.joinChatRoom(10L, 1L);
        assertThat(res.isJoinClosed()).isTrue();

        // 마감 해제 후 신규 입장 허용
        room.updateJoinClosed(false);
        ChatRoomResponseDto joinedRes = chatRoomService.joinChatRoom(10L, 2L);
        assertThat(joinedRes.isJoinClosed()).isFalse();
    }
}
