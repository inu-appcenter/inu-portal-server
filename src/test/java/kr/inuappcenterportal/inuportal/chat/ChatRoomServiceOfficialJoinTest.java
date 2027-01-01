package kr.inuappcenterportal.inuportal.chat;

import com.fasterxml.jackson.databind.ObjectMapper;
import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatRoom;
import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatRoomAutoJoinRule;
import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatRoomMember;
import kr.inuappcenterportal.inuportal.domain.chat.dto.ChatRoomResponseDto;
import kr.inuappcenterportal.inuportal.domain.chat.enums.AutoJoinTargetType;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatIdentityMode;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatMemberStatus;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatRoomType;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatMessageRepository;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatRoomAutoJoinRuleRepository;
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
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ChatRoomServiceOfficialJoinTest {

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
    @Mock private ChatRoomAutoJoinRuleRepository autoJoinRuleRepository;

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
        ReflectionTestUtils.setField(chatRoomService, "chatRoomAutoJoinRuleRepository", autoJoinRuleRepository);
    }

    @Test
    @DisplayName("신입생 전용 공식방에 이미 참여 중인 관리자는 joinChatRoom 호출 시 403 없이 입장된다")
    void joinChatRoom_allowsAlreadyJoinedAdminInFreshmanOfficialRoom() {
        Member admin = Member.builder().studentId("20200018").roles(List.of("ROLE_ADMIN")).build();
        ReflectionTestUtils.setField(admin, "id", 3L);

        ChatRoom room = ChatRoom.builder()
                .title("2026 신입생 공식 단톡방")
                .maxCapacity(5000)
                .identityMode(ChatIdentityMode.REAL_NAME)
                .type(ChatRoomType.OPEN)
                .creator(admin)
                .isOfficial(true)
                .build();
        ReflectionTestUtils.setField(room, "id", 43L);

        ChatRoomMember membership = ChatRoomMember.builder().chatRoom(room).member(admin).build();
        ReflectionTestUtils.setField(membership, "status", ChatMemberStatus.JOINED);

        when(chatRoomRepository.findByIdForUpdate(43L)).thenReturn(Optional.of(room));
        when(memberRepository.findById(3L)).thenReturn(Optional.of(admin));
        when(chatRoomMemberRepository.findByChatRoomAndMember(room, admin)).thenReturn(Optional.of(membership));
        when(chatRoomMemberRepository.countByChatRoomAndStatus(room, ChatMemberStatus.JOINED)).thenReturn(2);

        ChatRoomResponseDto res = chatRoomService.joinChatRoom(43L, 3L);

        assertThat(res.getId()).isEqualTo(43L);
        assertThat(res.isOwner()).isTrue();
    }

    @Test
    @DisplayName("비대상 일반 재학생이 비공개 신입생 전용 공식방에 신규 입장을 시도하면 NOT_ELIGIBLE_CHATROOM_MEMBER 403이 발생한다")
    void joinChatRoom_blocksNonEligibleStudentInNonDiscoverableFreshmanRoom() {
        Member admin = Member.builder().studentId("20200018").roles(List.of("ROLE_ADMIN")).build();
        ReflectionTestUtils.setField(admin, "id", 3L);
        Member student = Member.builder().studentId("20250001").roles(List.of("ROLE_USER")).build();
        ReflectionTestUtils.setField(student, "id", 6L);

        ChatRoom room = ChatRoom.builder()
                .title("2026 신입생 공식 단톡방")
                .maxCapacity(5000)
                .identityMode(ChatIdentityMode.REAL_NAME)
                .type(ChatRoomType.OPEN)
                .creator(admin)
                .isOfficial(true)
                .build();
        ReflectionTestUtils.setField(room, "id", 43L);

        ChatRoomAutoJoinRule rule = ChatRoomAutoJoinRule.builder()
                .chatRoom(room)
                .targetType(AutoJoinTargetType.FRESHMAN)
                .autoJoinEnabled(true)
                .discoverable(false)
                .build();

        when(chatRoomRepository.findByIdForUpdate(43L)).thenReturn(Optional.of(room));
        when(memberRepository.findById(6L)).thenReturn(Optional.of(student));
        when(chatRoomMemberRepository.findByChatRoomAndMember(room, student)).thenReturn(Optional.empty());
        when(autoJoinRuleRepository.findByChatRoomId(43L)).thenReturn(Optional.of(rule));

        assertThatThrownBy(() -> chatRoomService.joinChatRoom(43L, 6L))
                .isInstanceOf(MyException.class)
                .extracting("errorCode")
                .isEqualTo(MyErrorCode.NOT_ELIGIBLE_CHATROOM_MEMBER);
    }
}
