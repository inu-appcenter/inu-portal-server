package kr.inuappcenterportal.inuportal.chat;

import com.fasterxml.jackson.databind.ObjectMapper;
import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatMessage;
import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatRoom;
import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatRoomAutoJoinRule;
import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatRoomMember;
import kr.inuappcenterportal.inuportal.domain.chat.dto.ChatRoomCreateRequestDto;
import kr.inuappcenterportal.inuportal.domain.chat.dto.ChatRoomDelegateRequestDto;
import kr.inuappcenterportal.inuportal.domain.chat.dto.ChatRoomMemberResponseDto;
import kr.inuappcenterportal.inuportal.domain.chat.dto.ChatRoomResponseDto;
import kr.inuappcenterportal.inuportal.domain.chat.dto.OpenChatRoomResponseDto;
import kr.inuappcenterportal.inuportal.domain.chat.dto.PublicChatMessageResponseDto;
import kr.inuappcenterportal.inuportal.domain.chat.dto.UnreadTotalCountResponseDto;
import kr.inuappcenterportal.inuportal.domain.member.dto.MemberProfileResponseDto;
import kr.inuappcenterportal.inuportal.domain.chat.enums.AutoJoinTargetType;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatIdentityMode;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatMemberStatus;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatRoomStatus;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatRoomType;
import kr.inuappcenterportal.inuportal.domain.member.enums.MemberType;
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
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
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

    @Test
    @DisplayName("신입생이 나간 비공개 신입생 공식방은 본인 둘러보기(getOpenChatRooms) 맨 위에 노출되고, 재학생에게는 숨겨진다")
    void getOpenChatRooms_prependsEligibleHiddenOfficialOnlyForEligibleUnjoinedMember() {
        Member admin = Member.builder().studentId("20200018").roles(List.of("ROLE_ADMIN")).build();
        ReflectionTestUtils.setField(admin, "id", 3L);
        Member freshman = Member.builder().studentId("20260001").roles(List.of("ROLE_USER")).build();
        ReflectionTestUtils.setField(freshman, "id", 85L);
        ReflectionTestUtils.setField(freshman, "memberType", MemberType.FRESHMAN);
        ReflectionTestUtils.setField(freshman, "intipJoinedAt", LocalDateTime.now());
        Member student = Member.builder().studentId("20250001").roles(List.of("ROLE_USER")).build();
        ReflectionTestUtils.setField(student, "id", 6L);
        ReflectionTestUtils.setField(student, "memberType", MemberType.STUDENT);
        ReflectionTestUtils.setField(student, "intipJoinedAt", LocalDateTime.now());

        ChatRoom officialRoom = ChatRoom.builder()
                .title("2026 신입생 공식 단톡방")
                .maxCapacity(5000)
                .identityMode(ChatIdentityMode.REAL_NAME)
                .type(ChatRoomType.OPEN)
                .creator(admin)
                .isOfficial(true)
                .build();
        ReflectionTestUtils.setField(officialRoom, "id", 43L);
        ReflectionTestUtils.setField(officialRoom, "status", ChatRoomStatus.ACTIVE);
        ReflectionTestUtils.setField(officialRoom, "createDate", LocalDateTime.now());

        ChatRoomAutoJoinRule rule = ChatRoomAutoJoinRule.builder()
                .chatRoom(officialRoom)
                .targetType(AutoJoinTargetType.FRESHMAN)
                .autoJoinEnabled(true)
                .discoverable(false)
                .build();

        PageRequest pageable = PageRequest.of(0, 20);
        when(chatRoomRepository.findOpenChatRooms(null, pageable))
                .thenReturn(new PageImpl<>(Collections.emptyList(), pageable, 0));
        when(autoJoinRuleRepository.findAllHiddenActiveRulesWithChatRoom()).thenReturn(List.of(rule));

        // 1. 나간 신입생 → 맨 위에 노출
        when(memberRepository.findById(85L)).thenReturn(Optional.of(freshman));
        when(chatRoomMemberRepository.findAllByMemberAndStatus(freshman, ChatMemberStatus.JOINED)).thenReturn(List.of());
        when(chatRoomMemberRepository.findAllByMemberAndStatus(freshman, ChatMemberStatus.KICKED)).thenReturn(List.of());
        when(chatRoomMemberRepository.countParticipantsByRoomIds(List.of(43L), ChatMemberStatus.JOINED))
                .thenReturn(List.<Object[]>of(new Object[]{43L, 1L}));

        Page<OpenChatRoomResponseDto> freshmanLeftPage = chatRoomService.getOpenChatRooms(85L, null, pageable);
        assertThat(freshmanLeftPage.getContent()).hasSize(1);
        assertThat(freshmanLeftPage.getContent().get(0).getRoomId()).isEqualTo(43L);
        assertThat(freshmanLeftPage.getContent().get(0).isOfficial()).isTrue();
        assertThat(freshmanLeftPage.getContent().get(0).isJoined()).isFalse();

        // 2. 이미 참여 중인 신입생 → 중복 노출되지 않음
        ChatRoomMember joinedMembership = ChatRoomMember.builder().chatRoom(officialRoom).member(freshman).build();
        when(chatRoomMemberRepository.findAllByMemberAndStatus(freshman, ChatMemberStatus.JOINED)).thenReturn(List.of(joinedMembership));

        Page<OpenChatRoomResponseDto> freshmanJoinedPage = chatRoomService.getOpenChatRooms(85L, null, pageable);
        assertThat(freshmanJoinedPage.getContent()).isEmpty();

        // 3. 비대상 재학생 → 숨김
        when(memberRepository.findById(6L)).thenReturn(Optional.of(student));
        when(chatRoomMemberRepository.findAllByMemberAndStatus(student, ChatMemberStatus.JOINED)).thenReturn(List.of());
        when(chatRoomMemberRepository.findAllByMemberAndStatus(student, ChatMemberStatus.KICKED)).thenReturn(List.of());

        Page<OpenChatRoomResponseDto> studentPage = chatRoomService.getOpenChatRooms(6L, null, pageable);
        assertThat(studentPage.getContent()).isEmpty();
    }

    @Test
    @DisplayName("공식 1:1 상담방 참여자 목록에서 운영자는 익명화(isAdmin=true, isOwner=false)되고 신입생은 입학년도, 재학생은 마스킹 학번을 반환한다")
    void getParticipants_anonymizesOfficialAdminAndResolvesStudentIds() {
        Member admin = Member.builder().studentId("20200018").roles(List.of("ROLE_ADMIN")).build();
        ReflectionTestUtils.setField(admin, "id", 3L);
        ReflectionTestUtils.setField(admin, "nickname", "관리자");
        ReflectionTestUtils.setField(admin, "fireId", 5L);
        Member freshman = Member.builder().studentId("intip-test-freshman-01").roles(List.of("ROLE_USER")).build();
        ReflectionTestUtils.setField(freshman, "id", 85L);
        ReflectionTestUtils.setField(freshman, "nickname", "김신입");
        ReflectionTestUtils.setField(freshman, "fireId", 2L);
        ReflectionTestUtils.setField(freshman, "memberType", MemberType.FRESHMAN);
        ReflectionTestUtils.setField(freshman, "freshmanExpiresAt", LocalDateTime.of(2026, 12, 31, 23, 59));
        Member student = Member.builder().studentId("202512345").roles(List.of("ROLE_USER")).build();
        ReflectionTestUtils.setField(student, "id", 6L);
        ReflectionTestUtils.setField(student, "nickname", "재학생");
        ReflectionTestUtils.setField(student, "fireId", 3L);
        ReflectionTestUtils.setField(student, "memberType", MemberType.STUDENT);

        ChatRoom room = ChatRoom.builder()
                .title("INTIP 운영자")
                .maxCapacity(10)
                .identityMode(ChatIdentityMode.REAL_NAME)
                .type(ChatRoomType.PERSONAL)
                .creator(admin)
                .isOfficial(true)
                .build();
        ReflectionTestUtils.setField(room, "id", 43L);

        ChatRoomMember adminM = ChatRoomMember.builder().chatRoom(room).member(admin).build();
        ReflectionTestUtils.setField(adminM, "id", 101L);
        ReflectionTestUtils.setField(adminM, "status", ChatMemberStatus.JOINED);
        ChatRoomMember freshM = ChatRoomMember.builder().chatRoom(room).member(freshman).build();
        ReflectionTestUtils.setField(freshM, "id", 102L);
        ReflectionTestUtils.setField(freshM, "status", ChatMemberStatus.JOINED);
        ChatRoomMember stuM = ChatRoomMember.builder().chatRoom(room).member(student).build();
        ReflectionTestUtils.setField(stuM, "id", 103L);
        ReflectionTestUtils.setField(stuM, "status", ChatMemberStatus.JOINED);

        when(chatRoomRepository.findById(43L)).thenReturn(Optional.of(room));
        when(memberRepository.findById(85L)).thenReturn(Optional.of(freshman));
        when(chatRoomMemberRepository.findByChatRoomAndMember(room, freshman)).thenReturn(Optional.of(freshM));
        when(chatRoomMemberRepository.findAllByChatRoomAndStatus(room, ChatMemberStatus.JOINED))
                .thenReturn(List.of(adminM, freshM, stuM));
        when(chatRedisService.getOrAssignAdminNickname(43L, 3L)).thenReturn("운영자1");

        List<ChatRoomMemberResponseDto> result = chatRoomService.getParticipants(43L, 85L);

        assertThat(result).hasSize(3);
        ChatRoomMemberResponseDto adminDto = result.get(0);
        assertThat(adminDto.getNickname()).isEqualTo("운영자1");
        assertThat(adminDto.getStudentId()).isNull();
        assertThat(adminDto.getFireId()).isNull();
        assertThat(adminDto.isAdmin()).isTrue();
        assertThat(adminDto.isOwner()).isFalse();

        ChatRoomMemberResponseDto freshDto = result.get(1);
        assertThat(freshDto.getStudentId()).isEqualTo("2026");
        assertThat(freshDto.isMe()).isTrue();
        assertThat(freshDto.isAdmin()).isFalse();

        ChatRoomMemberResponseDto stuDto = result.get(2);
        assertThat(stuDto.getStudentId()).isEqualTo("2025***45");
        assertThat(stuDto.isAdmin()).isFalse();
    }

    @Test
    @DisplayName("공식 1:1 상담방에서 운영자 프로필 조회 시 개인정보가 모두 비노출되고 isAdmin=true를 반환한다")
    void getChatRoomMemberProfile_hidesOfficialAdminIdentity() {
        Member admin = Member.builder().studentId("20200018").roles(List.of("ROLE_ADMIN")).build();
        ReflectionTestUtils.setField(admin, "id", 3L);
        ReflectionTestUtils.setField(admin, "nickname", "관리자");
        ReflectionTestUtils.setField(admin, "fireId", 5L);
        Member freshman = Member.builder().studentId("intip-test-freshman-01").roles(List.of("ROLE_USER")).build();
        ReflectionTestUtils.setField(freshman, "id", 85L);
        ReflectionTestUtils.setField(freshman, "nickname", "김신입");

        ChatRoom room = ChatRoom.builder()
                .title("INTIP 운영자")
                .maxCapacity(10)
                .identityMode(ChatIdentityMode.REAL_NAME)
                .type(ChatRoomType.PERSONAL)
                .creator(admin)
                .isOfficial(true)
                .build();
        ReflectionTestUtils.setField(room, "id", 43L);

        ChatRoomMember adminM = ChatRoomMember.builder().chatRoom(room).member(admin).build();
        ReflectionTestUtils.setField(adminM, "id", 101L);
        ChatRoomMember freshM = ChatRoomMember.builder().chatRoom(room).member(freshman).build();
        ReflectionTestUtils.setField(freshM, "id", 102L);
        ReflectionTestUtils.setField(freshM, "status", ChatMemberStatus.JOINED);

        when(chatRoomRepository.findById(43L)).thenReturn(Optional.of(room));
        when(memberRepository.findById(85L)).thenReturn(Optional.of(freshman));
        when(chatRoomMemberRepository.findByChatRoomAndMember(room, freshman)).thenReturn(Optional.of(freshM));
        when(chatRoomMemberRepository.findById(101L)).thenReturn(Optional.of(adminM));
        when(chatRedisService.getOrAssignAdminNickname(43L, 3L)).thenReturn("운영자1");

        MemberProfileResponseDto profile = chatRoomService.getChatRoomMemberProfile(43L, 101L, 85L);

        assertThat(profile.getNickname()).isEqualTo("운영자1");
        assertThat(profile.getRealName()).isNull();
        assertThat(profile.getMaskedStudentId()).isNull();
        assertThat(profile.getFireId()).isNull();
        assertThat(profile.getDepartment()).isNull();
        assertThat(profile.getDepartmentName()).isNull();
        assertThat(profile.getFriendStatus()).isEqualTo("NONE");
        assertThat(profile.getFriendId()).isNull();
        assertThat(profile.isAdmin()).isTrue();
    }

    @Test
    @DisplayName("공식 1:1 상담방에서 운영자를 대상으로 1:1 채팅 생성 시 INVALID_OFFICIAL_CHAT_TARGET 예외가 발생한다")
    void createOrGetPersonalChatRoomFromParticipant_blocksOfficialAdminTarget() {
        Member admin = Member.builder().studentId("20200018").roles(List.of("ROLE_ADMIN")).build();
        ReflectionTestUtils.setField(admin, "id", 3L);
        Member student = Member.builder().studentId("20260001").roles(List.of("ROLE_USER")).build();
        ReflectionTestUtils.setField(student, "id", 85L);

        ChatRoom room = ChatRoom.builder()
                .title("INTIP 운영자")
                .maxCapacity(10)
                .identityMode(ChatIdentityMode.REAL_NAME)
                .type(ChatRoomType.PERSONAL)
                .creator(admin)
                .isOfficial(true)
                .build();
        ReflectionTestUtils.setField(room, "id", 43L);

        ChatRoomMember adminM = ChatRoomMember.builder().chatRoom(room).member(admin).build();
        ReflectionTestUtils.setField(adminM, "id", 101L);
        ReflectionTestUtils.setField(adminM, "status", ChatMemberStatus.JOINED);
        ChatRoomMember studentM = ChatRoomMember.builder().chatRoom(room).member(student).build();
        ReflectionTestUtils.setField(studentM, "id", 102L);
        ReflectionTestUtils.setField(studentM, "status", ChatMemberStatus.JOINED);

        when(chatRoomRepository.findById(43L)).thenReturn(Optional.of(room));
        when(memberRepository.findById(85L)).thenReturn(Optional.of(student));
        when(chatRoomMemberRepository.findByChatRoomAndMember(room, student)).thenReturn(Optional.of(studentM));
        when(chatRoomMemberRepository.findById(101L)).thenReturn(Optional.of(adminM));

        assertThatThrownBy(() -> chatRoomService.createOrGetPersonalChatRoomFromParticipant(43L, 101L, 85L))
                .isInstanceOf(MyException.class)
                .extracting("errorCode")
                .isEqualTo(MyErrorCode.INVALID_OFFICIAL_CHAT_TARGET);
    }

    @Test
    @DisplayName("공식방에서는 방장이 아닌 다른 ROLE_ADMIN도 일반 학생을 강퇴할 수 있고, 운영자 강퇴는 차단된다")
    void kickMember_officialRoomAllowsOtherAdminAndBlocksKickingAdmin() {
        Member creatorAdmin = Member.builder().studentId("20200018").roles(List.of("ROLE_ADMIN")).build();
        ReflectionTestUtils.setField(creatorAdmin, "id", 3L);
        Member otherAdmin = Member.builder().studentId("20200019").roles(List.of("ROLE_ADMIN")).build();
        ReflectionTestUtils.setField(otherAdmin, "id", 4L);
        Member student = Member.builder().studentId("20260001").roles(List.of("ROLE_USER")).build();
        ReflectionTestUtils.setField(student, "id", 85L);

        ChatRoom room = ChatRoom.builder()
                .title("2026 신입생 톡방")
                .maxCapacity(5000)
                .identityMode(ChatIdentityMode.REAL_NAME)
                .type(ChatRoomType.OPEN)
                .creator(creatorAdmin)
                .isOfficial(true)
                .build();
        ReflectionTestUtils.setField(room, "id", 43L);

        ChatRoomMember creatorM = ChatRoomMember.builder().chatRoom(room).member(creatorAdmin).build();
        ReflectionTestUtils.setField(creatorM, "id", 101L);
        ChatRoomMember studentM = ChatRoomMember.builder().chatRoom(room).member(student).build();
        ReflectionTestUtils.setField(studentM, "id", 102L);
        ReflectionTestUtils.setField(studentM, "status", ChatMemberStatus.JOINED);

        when(chatRoomRepository.findById(43L)).thenReturn(Optional.of(room));
        when(memberRepository.findById(4L)).thenReturn(Optional.of(otherAdmin));
        when(chatRoomMemberRepository.findById(102L)).thenReturn(Optional.of(studentM));
        when(chatRoomMemberRepository.findById(101L)).thenReturn(Optional.of(creatorM));

        chatRoomService.kickMember(43L, 102L, 4L);
        assertThat(studentM.getStatus()).isEqualTo(ChatMemberStatus.KICKED);
        verify(chatRedisService).removeAllUserSessionsFromRoom(43L, 85L);

        assertThatThrownBy(() -> chatRoomService.kickMember(43L, 101L, 4L))
                .isInstanceOf(MyException.class)
                .extracting("errorCode")
                .isEqualTo(MyErrorCode.INVALID_INPUT);
    }

    @Test
    @DisplayName("공식방에서는 방장 위임(delegateOwner)이 차단된다")
    void delegateOwner_blocksOfficialRoom() {
        Member admin = Member.builder().studentId("20200018").roles(List.of("ROLE_ADMIN")).build();
        ReflectionTestUtils.setField(admin, "id", 3L);

        ChatRoom room = ChatRoom.builder()
                .title("2026 신입생 톡방")
                .maxCapacity(5000)
                .identityMode(ChatIdentityMode.REAL_NAME)
                .type(ChatRoomType.OPEN)
                .creator(admin)
                .isOfficial(true)
                .build();
        ReflectionTestUtils.setField(room, "id", 43L);

        ChatRoomDelegateRequestDto req = new ChatRoomDelegateRequestDto();
        ReflectionTestUtils.setField(req, "newOwnerChatRoomMemberId", 102L);

        when(chatRoomRepository.findById(43L)).thenReturn(Optional.of(room));

        assertThatThrownBy(() -> chatRoomService.delegateOwner(43L, req, 3L))
                .isInstanceOf(MyException.class)
                .extracting("errorCode")
                .isEqualTo(MyErrorCode.HAS_NOT_POST_AUTHORIZATION);
    }

    @Test
    @DisplayName("신규·재입장 일반 회원은 '들어왔어요.' 시스템 메시지를 발송하고, 공식방 운영자 입장은 발송하지 않는다")
    void joinChatRoom_sendsEnterSystemMessageOnlyForRegularJoinAndRejoin() {
        Member admin = Member.builder().studentId("20200018").roles(List.of("ROLE_ADMIN")).build();
        ReflectionTestUtils.setField(admin, "id", 3L);
        ReflectionTestUtils.setField(admin, "nickname", "관리자");

        Member student = Member.builder().studentId("20260001").roles(List.of("ROLE_USER")).build();
        ReflectionTestUtils.setField(student, "id", 85L);
        ReflectionTestUtils.setField(student, "nickname", "김신입");

        ChatRoom room = ChatRoom.builder()
                .title("2026 신입생 톡방")
                .maxCapacity(5000)
                .identityMode(ChatIdentityMode.NICKNAME)
                .type(ChatRoomType.OPEN)
                .creator(admin)
                .isOfficial(true)
                .build();
        ReflectionTestUtils.setField(room, "id", 43L);
        ReflectionTestUtils.setField(room, "status", ChatRoomStatus.ACTIVE);

        when(chatRoomRepository.findByIdForUpdate(43L)).thenReturn(Optional.of(room));
        when(memberRepository.findById(85L)).thenReturn(Optional.of(student));
        when(memberRepository.findById(3L)).thenReturn(Optional.of(admin));
        when(chatRoomMemberRepository.findByChatRoomAndMember(room, student)).thenReturn(Optional.empty());
        when(chatRoomMemberRepository.findByChatRoomAndMember(room, admin)).thenReturn(Optional.empty());
        when(chatRoomMemberRepository.countByChatRoomAndStatus(room, ChatMemberStatus.JOINED)).thenReturn(2);
        when(chatRoomMemberRepository.save(any(ChatRoomMember.class))).thenAnswer(inv -> {
            ChatRoomMember saved = inv.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 200L);
            return saved;
        });

        chatRoomService.joinChatRoom(43L, 85L);
        ArgumentCaptor<ChatMessage> msgCaptor = ArgumentCaptor.forClass(ChatMessage.class);
        verify(chatMessageRepository).save(msgCaptor.capture());
        assertThat(msgCaptor.getValue().getSenderNickname()).isEqualTo("알림");
        assertThat(msgCaptor.getValue().getContent()).isEqualTo("김신입님이 들어왔어요.");

        // 공식방 운영자 신규 입장은 시스템 메시지를 남기지 않는다
        org.mockito.Mockito.clearInvocations(chatMessageRepository);
        chatRoomService.joinChatRoom(43L, 3L);
        verify(chatMessageRepository, never()).save(any(ChatMessage.class));
    }

    @Test
    @DisplayName("getTotalUnreadCount는 ACTIVE 방만 대상으로 '알림' 시스템 메시지를 제외해 집계한다")
    void getTotalUnreadCount_excludesSystemMessagesAndInactiveRooms() {
        Member student = Member.builder().studentId("20260001").roles(List.of("ROLE_USER")).build();
        ReflectionTestUtils.setField(student, "id", 85L);

        ChatRoom activeRoom = ChatRoom.builder().title("활성방").maxCapacity(10).type(ChatRoomType.OPEN).creator(student).build();
        ReflectionTestUtils.setField(activeRoom, "status", ChatRoomStatus.ACTIVE);
        ChatRoom closedRoom = ChatRoom.builder().title("폐쇄방").maxCapacity(10).type(ChatRoomType.OPEN).creator(student).build();
        ReflectionTestUtils.setField(closedRoom, "status", ChatRoomStatus.CLOSED);

        ChatRoomMember activeM = ChatRoomMember.builder().chatRoom(activeRoom).member(student).build();
        ReflectionTestUtils.setField(activeM, "lastReadMessageId", 10L);
        ChatRoomMember closedM = ChatRoomMember.builder().chatRoom(closedRoom).member(student).build();
        ReflectionTestUtils.setField(closedM, "lastReadMessageId", 0L);

        when(memberRepository.findById(85L)).thenReturn(Optional.of(student));
        when(chatRoomMemberRepository.findAllByMemberAndStatus(student, ChatMemberStatus.JOINED))
                .thenReturn(List.of(activeM, closedM));
        when(chatMessageRepository.countByChatRoomAndIdGreaterThanAndSenderNicknameNot(activeRoom, 10L, "알림"))
                .thenReturn(3L);

        UnreadTotalCountResponseDto res = chatRoomService.getTotalUnreadCount(85L);
        assertThat(res.getTotalUnreadCount()).isEqualTo(3L);
        verify(chatMessageRepository, never())
                .countByChatRoomAndIdGreaterThanAndSenderNicknameNot(closedRoom, 0L, "알림");
    }

    @Test
    @DisplayName("getPublicMessages는 비공개 공식방·폐쇄 방을 차단하고 실명제 공개방의 발신자 실명을 마스킹한다")
    void getPublicMessages_blocksHiddenOfficialAndClosedRoomsAndMasksRealName() {
        Member admin = Member.builder().studentId("20200018").roles(List.of("ROLE_ADMIN")).build();
        ReflectionTestUtils.setField(admin, "id", 3L);

        ChatRoom hiddenOfficial = ChatRoom.builder()
                .title("2026 신입생 톡방")
                .maxCapacity(5000)
                .identityMode(ChatIdentityMode.REAL_NAME)
                .type(ChatRoomType.OPEN)
                .creator(admin)
                .isOfficial(true)
                .build();
        ReflectionTestUtils.setField(hiddenOfficial, "id", 43L);
        ReflectionTestUtils.setField(hiddenOfficial, "status", ChatRoomStatus.ACTIVE);
        ChatRoomAutoJoinRule hiddenRule = ChatRoomAutoJoinRule.builder()
                .chatRoom(hiddenOfficial)
                .targetType(AutoJoinTargetType.ADMISSION_YEAR)
                .targetValue("2026")
                .autoJoinEnabled(true)
                .discoverable(false)
                .build();

        when(chatRoomRepository.findById(43L)).thenReturn(Optional.of(hiddenOfficial));
        when(autoJoinRuleRepository.findByChatRoomId(43L)).thenReturn(Optional.of(hiddenRule));

        assertThatThrownBy(() -> chatRoomService.getPublicMessages(43L))
                .isInstanceOf(MyException.class)
                .extracting("errorCode")
                .isEqualTo(MyErrorCode.HAS_NOT_POST_AUTHORIZATION);

        ChatRoom closedRoom = ChatRoom.builder()
                .title("폐쇄된 방")
                .maxCapacity(100)
                .type(ChatRoomType.OPEN)
                .creator(admin)
                .build();
        ReflectionTestUtils.setField(closedRoom, "id", 44L);
        ReflectionTestUtils.setField(closedRoom, "status", ChatRoomStatus.CLOSED);
        when(chatRoomRepository.findById(44L)).thenReturn(Optional.of(closedRoom));

        assertThatThrownBy(() -> chatRoomService.getPublicMessages(44L))
                .isInstanceOf(MyException.class)
                .extracting("errorCode")
                .isEqualTo(MyErrorCode.HAS_NOT_POST_AUTHORIZATION);

        ChatRoom publicRealName = ChatRoom.builder()
                .title("공개 실명방")
                .maxCapacity(100)
                .identityMode(ChatIdentityMode.REAL_NAME)
                .type(ChatRoomType.OPEN)
                .creator(admin)
                .build();
        ReflectionTestUtils.setField(publicRealName, "id", 45L);
        ReflectionTestUtils.setField(publicRealName, "status", ChatRoomStatus.ACTIVE);
        when(chatRoomRepository.findById(45L)).thenReturn(Optional.of(publicRealName));
        when(autoJoinRuleRepository.findByChatRoomId(45L)).thenReturn(Optional.empty());
        ChatMessage realNameMsg = ChatMessage.builder()
                .id(1001L).chatRoom(publicRealName).sender(admin)
                .senderNickname("홍길동").content("안녕하세요").imageCount(0).build();
        ChatMessage systemMsg = ChatMessage.builder()
                .id(1002L).chatRoom(publicRealName).sender(admin)
                .senderNickname("알림").content("김신입님이 들어왔어요.").imageCount(0).build();
        when(chatMessageRepository.findTop2ByChatRoomOrderByCreateDateDesc(publicRealName))
                .thenReturn(List.of(systemMsg, realNameMsg));

        List<PublicChatMessageResponseDto> res = chatRoomService.getPublicMessages(45L);
        assertThat(res).hasSize(2);
        assertThat(res.get(0).getSenderNickname()).isEqualTo("알림");
        assertThat(res.get(1).getSenderNickname()).isEqualTo("인천대 학생");
    }

    @Test
    @DisplayName("일반 오픈채팅방 생성 시 REAL_NAME(실명) 모드는 INVALID_INPUT으로 거부된다")
    void createChatRoom_blocksRealNameForOpenRoom() {
        Member creator = Member.builder().studentId("20260001").roles(List.of("ROLE_USER")).build();
        ReflectionTestUtils.setField(creator, "id", 1L);

        ChatRoomCreateRequestDto req = new ChatRoomCreateRequestDto();
        ReflectionTestUtils.setField(req, "title", "실명 오픈방");
        ReflectionTestUtils.setField(req, "type", ChatRoomType.OPEN);
        ReflectionTestUtils.setField(req, "identityMode", ChatIdentityMode.REAL_NAME);

        when(memberRepository.findById(1L)).thenReturn(Optional.of(creator));

        assertThatThrownBy(() -> chatRoomService.createChatRoom(req, null, 1L))
                .isInstanceOf(MyException.class)
                .extracting("errorCode")
                .isEqualTo(MyErrorCode.INVALID_INPUT);
    }

    @Test
    @DisplayName("sendOfficialAdminMessage는 비참여 관리자도 INTIP 운영자 명의로 발송 및 공지 고정할 수 있고 비관리자는 차단된다")
    void sendOfficialAdminMessage_sendsAsOfficialAdminAndPinsNotice() {
        Member admin = Member.builder().studentId("20200018").roles(List.of("ROLE_ADMIN")).build();
        ReflectionTestUtils.setField(admin, "id", 3L);
        ReflectionTestUtils.setField(admin, "nickname", "관리자실명");
        Member user = Member.builder().studentId("20260001").roles(List.of("ROLE_USER")).build();
        ReflectionTestUtils.setField(user, "id", 85L);

        ChatRoom officialOpen = ChatRoom.builder()
                .title("2026 신입생 톡방")
                .maxCapacity(5000)
                .identityMode(ChatIdentityMode.REAL_NAME)
                .type(ChatRoomType.OPEN)
                .creator(admin)
                .isOfficial(true)
                .build();
        ReflectionTestUtils.setField(officialOpen, "id", 43L);
        ReflectionTestUtils.setField(officialOpen, "status", ChatRoomStatus.ACTIVE);

        when(memberRepository.findById(3L)).thenReturn(Optional.of(admin));
        when(memberRepository.findById(85L)).thenReturn(Optional.of(user));
        when(chatRoomRepository.findById(43L)).thenReturn(Optional.of(officialOpen));
        when(chatRedisService.getRoomUserIds(43L)).thenReturn(java.util.Set.of());
        when(chatRoomMemberRepository.countByChatRoomAndStatus(officialOpen, ChatMemberStatus.JOINED)).thenReturn(11);
        when(chatRoomMemberRepository.findAllByChatRoomAndStatus(officialOpen, ChatMemberStatus.JOINED)).thenReturn(List.of());

        kr.inuappcenterportal.inuportal.domain.chat.dto.ChatMessageResponseDto sent =
                chatRoomService.sendOfficialAdminMessage(43L, "개강 안내입니다.", true, 3L);

        assertThat(sent.getSenderNickname()).isEqualTo("INTIP 운영자");
        assertThat(sent.getSenderHash()).isEqualTo("OFFICIAL_ADMIN");
        assertThat(sent.getSenderChatRoomMemberId()).isNull();
        assertThat(sent.getContent()).isEqualTo("개강 안내입니다.");
        assertThat(officialOpen.getPinnedMessageContent()).isEqualTo("개강 안내입니다.");
        assertThat(officialOpen.getPinnedMessageSender()).isEqualTo("INTIP 운영자");

        assertThatThrownBy(() -> chatRoomService.sendOfficialAdminMessage(43L, "사칭 시도", false, 85L))
                .isInstanceOf(MyException.class)
                .extracting("errorCode")
                .isEqualTo(MyErrorCode.NOT_ADMIN);
    }
}
