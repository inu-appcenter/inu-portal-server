package kr.inuappcenterportal.inuportal.domain.chat.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatMessage;
import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatRoom;
import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatRoomMember;
import kr.inuappcenterportal.inuportal.domain.chat.dto.ChatMessageRequestDto;
import kr.inuappcenterportal.inuportal.domain.chat.dto.ChatRoomCreateRequestDto;
import kr.inuappcenterportal.inuportal.domain.chat.dto.ChatRoomMemberResponseDto;
import kr.inuappcenterportal.inuportal.domain.chat.dto.ChatRoomResponseDto;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatIdentityMode;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatMemberStatus;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatRoomType;
import kr.inuappcenterportal.inuportal.domain.chat.enums.MessageType;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatMessageRepository;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatRoomMemberRepository;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatRoomRepository;
import kr.inuappcenterportal.inuportal.domain.department.model.SchoolDepartment;
import kr.inuappcenterportal.inuportal.domain.firebase.service.FcmAsyncService;
import kr.inuappcenterportal.inuportal.domain.image.service.ImageService;
import kr.inuappcenterportal.inuportal.domain.member.dto.MemberProfileResponseDto;
import kr.inuappcenterportal.inuportal.domain.member.enums.FriendStatus;
import kr.inuappcenterportal.inuportal.domain.member.enums.RealNameSource;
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
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ChatRoomServiceP1IdentityModeTest {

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
    }

    private Member member(long id, String studentId, String nickname, String realName) {
        Member m = Member.builder().studentId(studentId).roles(List.of("ROLE_USER")).build();
        ReflectionTestUtils.setField(m, "id", id);
        m.updateNickName(nickname);
        if (realName != null) {
            m.updateRealName(realName, RealNameSource.PORTAL_SCRAPE);
        }
        return m;
    }

    private ChatRoomMember membership(long id, ChatRoom room, Member member) {
        ChatRoomMember cm = ChatRoomMember.builder().chatRoom(room).member(member).build();
        ReflectionTestUtils.setField(cm, "id", id);
        return cm;
    }

    private ChatMessageRequestDto messageRequest(Long roomId, String content) {
        ChatMessageRequestDto dto = new ChatMessageRequestDto();
        ReflectionTestUtils.setField(dto, "roomId", roomId);
        ReflectionTestUtils.setField(dto, "content", content);
        ReflectionTestUtils.setField(dto, "messageType", MessageType.TEXT);
        ReflectionTestUtils.setField(dto, "imageCount", 0);
        return dto;
    }

    @Test
    @DisplayName("오픈채팅 생성 시 REAL_NAME은 거부하고 구버전 isAnonymous 하위호환은 동작한다")
    void createChatRoom_identityModesAndLegacyCompatibility() {
        Member creator = member(1L, "202400001", "닉네임", "김철수");
        when(memberRepository.findById(1L)).thenReturn(Optional.of(creator));
        when(chatRoomRepository.save(any(ChatRoom.class))).thenAnswer(inv -> {
            ChatRoom saved = inv.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 10L);
            return saved;
        });

        // 오픈채팅은 닉네임·익명만 허용하므로 REAL_NAME 생성은 거부한다 (#687)
        ChatRoomCreateRequestDto realNameReq = new ChatRoomCreateRequestDto();
        ReflectionTestUtils.setField(realNameReq, "title", "실명 오픈방");
        ReflectionTestUtils.setField(realNameReq, "maxCapacity", 50);
        ReflectionTestUtils.setField(realNameReq, "type", ChatRoomType.OPEN);
        ReflectionTestUtils.setField(realNameReq, "identityMode", ChatIdentityMode.REAL_NAME);

        assertThatThrownBy(() -> chatRoomService.createChatRoom(realNameReq, null, 1L))
                .isInstanceOfSatisfying(MyException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(MyErrorCode.INVALID_INPUT));
        verify(chatRoomRepository, never()).save(any(ChatRoom.class));

        // 구버전 클라이언트: isAnonymous=true만 전달
        ChatRoomCreateRequestDto legacyAnonReq = new ChatRoomCreateRequestDto();
        ReflectionTestUtils.setField(legacyAnonReq, "title", "구버전 익명방");
        ReflectionTestUtils.setField(legacyAnonReq, "maxCapacity", 50);
        ReflectionTestUtils.setField(legacyAnonReq, "type", ChatRoomType.OPEN);
        ReflectionTestUtils.setField(legacyAnonReq, "isAnonymous", true);

        ChatRoomResponseDto legacyAnonRes = chatRoomService.createChatRoom(legacyAnonReq, null, 1L);
        assertThat(legacyAnonRes.getIdentityMode()).isEqualTo(ChatIdentityMode.ANONYMOUS);
        assertThat(legacyAnonRes.isAnonymous()).isTrue();

        // 구버전 클라이언트: isAnonymous=false만 전달 -> NICKNAME
        ChatRoomCreateRequestDto legacyNickReq = new ChatRoomCreateRequestDto();
        ReflectionTestUtils.setField(legacyNickReq, "title", "구버전 닉네임방");
        ReflectionTestUtils.setField(legacyNickReq, "maxCapacity", 50);
        ReflectionTestUtils.setField(legacyNickReq, "type", ChatRoomType.OPEN);
        ReflectionTestUtils.setField(legacyNickReq, "isAnonymous", false);

        ChatRoomResponseDto legacyNickRes = chatRoomService.createChatRoom(legacyNickReq, null, 1L);
        assertThat(legacyNickRes.getIdentityMode()).isEqualTo(ChatIdentityMode.NICKNAME);
        assertThat(legacyNickRes.isAnonymous()).isFalse();
    }

    @Test
    @DisplayName("REAL_NAME 오픈방에서는 실명을 표시하고, 실명 미등록자는 닉네임으로 폴백한다")
    void sendMessage_realNameRoom_usesRealNameWithNicknameFallback() {
        Member withRealName = member(1L, "202400001", "별명A", "박영희");
        Member withoutRealName = member(2L, "202400002", "별명B", null);
        ChatRoom room = ChatRoom.builder()
                .title("실명방")
                .maxCapacity(50)
                .type(ChatRoomType.OPEN)
                .identityMode(ChatIdentityMode.REAL_NAME)
                .creator(withRealName)
                .build();
        ReflectionTestUtils.setField(room, "id", 10L);
        ChatRoomMember cm1 = membership(11L, room, withRealName);
        ChatRoomMember cm2 = membership(12L, room, withoutRealName);

        when(chatRoomRepository.findById(10L)).thenReturn(Optional.of(room));
        when(memberRepository.findById(1L)).thenReturn(Optional.of(withRealName));
        when(memberRepository.findById(2L)).thenReturn(Optional.of(withoutRealName));
        when(chatRoomMemberRepository.findByChatRoomAndMember(room, withRealName)).thenReturn(Optional.of(cm1));
        when(chatRoomMemberRepository.findByChatRoomAndMember(room, withoutRealName)).thenReturn(Optional.of(cm2));
        when(chatRedisService.getRoomUserIds(10L)).thenReturn(Set.of("1", "2"));
        when(chatRoomMemberRepository.countByChatRoomAndStatus(room, ChatMemberStatus.JOINED)).thenReturn(2);
        when(chatRoomMemberRepository.findAllByChatRoomAndStatus(room, ChatMemberStatus.JOINED)).thenReturn(List.of(cm1, cm2));

        chatRoomService.sendMessage(messageRequest(10L, "안녕"), 1L);
        chatRoomService.sendMessage(messageRequest(10L, "반가워"), 2L);

        ArgumentCaptor<ChatMessage> captor = ArgumentCaptor.forClass(ChatMessage.class);
        verify(chatMessageRepository, org.mockito.Mockito.times(2)).saveAndFlush(captor.capture());
        assertThat(captor.getAllValues().get(0).getSenderNickname()).isEqualTo("박영희");
        assertThat(captor.getAllValues().get(1).getSenderNickname()).isEqualTo("별명B");
    }

    @Test
    @DisplayName("익명방에서 DB에 영속 저장된 anonymousNickname이 있으면 Redis 재발급 없이 유지하고 캐시에 복원한다")
    void getParticipants_anonymousNickname_persistedInDb() {
        Member owner = member(1L, "202400001", "별명A", "박영희");
        ChatRoom room = ChatRoom.builder()
                .title("익명방")
                .maxCapacity(50)
                .type(ChatRoomType.OPEN)
                .identityMode(ChatIdentityMode.ANONYMOUS)
                .creator(owner)
                .build();
        ReflectionTestUtils.setField(room, "id", 10L);
        ChatRoomMember cm = membership(11L, room, owner);
        cm.assignAnonymousNickname("익명777");

        when(chatRoomRepository.findById(10L)).thenReturn(Optional.of(room));
        when(memberRepository.findById(1L)).thenReturn(Optional.of(owner));
        when(chatRoomMemberRepository.findByChatRoomAndMember(room, owner)).thenReturn(Optional.of(cm));
        when(chatRoomMemberRepository.findAllByChatRoomAndStatus(room, ChatMemberStatus.JOINED)).thenReturn(List.of(cm));

        List<ChatRoomMemberResponseDto> participants = chatRoomService.getParticipants(10L, 1L);

        assertThat(participants).hasSize(1);
        assertThat(participants.get(0).getNickname()).isEqualTo("익명777");
        assertThat(participants.get(0).getStudentId()).isNull();
        verify(chatRedisService).cacheAnonymousNickname(10L, 1L, "익명777");
        verify(chatRedisService, never()).getOrAssignAnonymousNickname(10L, 1L);
    }

    @Test
    @DisplayName("NICKNAME 오픈방 참여자 프로필은 닉네임과 통합 학과명을 반환하고 실명은 숨긴다")
    void getChatRoomMemberProfile_nicknameMode_hidesRealName() {
        Member owner = member(1L, "202400001", "나", "김민수");
        Member target = member(2L, "202401234", "불꽃이", "이지훈");
        SchoolDepartment dept = SchoolDepartment.create("0000077", "컴퓨터공학부", 2026, "1");
        target.updateSchoolDepartment(dept);

        ChatRoom room = ChatRoom.builder()
                .title("닉네임방")
                .maxCapacity(50)
                .type(ChatRoomType.OPEN)
                .identityMode(ChatIdentityMode.NICKNAME)
                .creator(owner)
                .build();
        ReflectionTestUtils.setField(room, "id", 10L);
        ChatRoomMember cm1 = membership(11L, room, owner);
        ChatRoomMember cm2 = membership(12L, room, target);

        when(chatRoomRepository.findById(10L)).thenReturn(Optional.of(room));
        when(memberRepository.findById(1L)).thenReturn(Optional.of(owner));
        when(chatRoomMemberRepository.findByChatRoomAndMember(room, owner)).thenReturn(Optional.of(cm1));
        when(chatRoomMemberRepository.findById(12L)).thenReturn(Optional.of(cm2));
        when(blockRepository.existsByBlockerAndBlocked(any(), any())).thenReturn(false);
        when(friendRepository.findByRequesterAndReceiver(any(), any())).thenReturn(Optional.empty());

        MemberProfileResponseDto profile = chatRoomService.getChatRoomMemberProfile(10L, 12L, 1L);

        assertThat(profile.getNickname()).isEqualTo("불꽃이");
        assertThat(profile.getRealName()).isNull();
        assertThat(profile.getDepartmentName()).isEqualTo("컴퓨터공학부");
        assertThat(profile.getMaskedStudentId()).isEqualTo("2024***34");
    }

    @Test
    @DisplayName("NICKNAME 오픈방 참여자에게서 1:1 방을 개설하면 출발 방의 NICKNAME 모드를 유지한다")
    void createOrGetPersonalChatRoomFromParticipant_keepsNicknameMode() {
        Member requester = member(1L, "202400001", "닉A", "김민수");
        Member target = member(2L, "202400002", "닉B", "박지민");
        ChatRoom sourceRoom = ChatRoom.builder()
                .title("닉네임 오픈방")
                .maxCapacity(50)
                .type(ChatRoomType.OPEN)
                .identityMode(ChatIdentityMode.NICKNAME)
                .creator(requester)
                .build();
        ReflectionTestUtils.setField(sourceRoom, "id", 10L);
        ChatRoomMember cm1 = membership(11L, sourceRoom, requester);
        ChatRoomMember cm2 = membership(12L, sourceRoom, target);

        when(chatRoomRepository.findById(10L)).thenReturn(Optional.of(sourceRoom));
        when(memberRepository.findById(1L)).thenReturn(Optional.of(requester));
        when(chatRoomMemberRepository.findByChatRoomAndMember(sourceRoom, requester)).thenReturn(Optional.of(cm1));
        when(chatRoomMemberRepository.findById(12L)).thenReturn(Optional.of(cm2));
        when(blockRepository.existsByBlockerAndBlocked(any(), any())).thenReturn(false);
        when(chatRoomMemberRepository.findAllByMemberAndStatus(requester, ChatMemberStatus.JOINED)).thenReturn(List.of());
        when(chatRoomRepository.save(any(ChatRoom.class))).thenAnswer(inv -> {
            ChatRoom saved = inv.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 99L);
            return saved;
        });

        ChatRoomResponseDto response = chatRoomService.createOrGetPersonalChatRoomFromParticipant(10L, 12L, 1L);

        assertThat(response.getIdentityMode()).isEqualTo(ChatIdentityMode.NICKNAME);
        assertThat(response.isAnonymous()).isFalse();
        assertThat(response.getType()).isEqualTo(ChatRoomType.PERSONAL);
    }

    @Test
    @DisplayName("비로그인 오픈채팅 목록 조회 시 REAL_NAME 방의 방장 실명은 마스킹되고 로그인 시에는 그대로 반환된다")
    void getOpenChatRooms_masksRealNameOwnerWhenUnauthenticated() {
        Member owner = member(1L, "202400001", "닉A", "김민수");
        ChatRoom realNameRoom = ChatRoom.builder()
                .title("실명 오픈방")
                .maxCapacity(50)
                .type(ChatRoomType.OPEN)
                .identityMode(ChatIdentityMode.REAL_NAME)
                .creator(owner)
                .build();
        ReflectionTestUtils.setField(realNameRoom, "id", 10L);

        org.springframework.data.domain.Page<ChatRoom> page =
                new org.springframework.data.domain.PageImpl<>(List.of(realNameRoom));
        when(chatRoomRepository.findOpenChatRooms(any(), any())).thenReturn(page);
        when(chatRoomMemberRepository.countParticipantsByRoomIds(List.of(10L), ChatMemberStatus.JOINED))
                .thenReturn(List.<Object[]>of(new Object[]{10L, 3L}));
        when(memberRepository.findById(1L)).thenReturn(Optional.of(owner));
        when(chatRoomMemberRepository.findAllByMemberAndStatus(owner, ChatMemberStatus.JOINED))
                .thenReturn(List.of());
        when(chatRoomMemberRepository.findByChatRoomAndMember(realNameRoom, owner))
                .thenReturn(Optional.empty());

        var unauthResult = chatRoomService.getOpenChatRooms(null, null, org.springframework.data.domain.PageRequest.of(0, 5));
        assertThat(unauthResult.getContent().get(0).getOwnerNickname()).isEqualTo("인천대 학생");

        var authResult = chatRoomService.getOpenChatRooms(1L, null, org.springframework.data.domain.PageRequest.of(0, 5));
        assertThat(authResult.getContent().get(0).getOwnerNickname()).isEqualTo("김민수");
    }
}
