package kr.inuappcenterportal.inuportal.chat;

import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatMessage;
import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatMessageReaction;
import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatRoom;
import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatRoomMember;
import kr.inuappcenterportal.inuportal.domain.chat.dto.ChatMessageReactionDetailDto;
import kr.inuappcenterportal.inuportal.domain.chat.dto.ChatReactionSummaryDto;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatIdentityMode;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatMemberStatus;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatRoomType;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatMessageReactionRepository;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatMessageRepository;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatRoomMemberRepository;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatRoomRepository;
import kr.inuappcenterportal.inuportal.domain.chat.service.ChatMessageReactionService;
import kr.inuappcenterportal.inuportal.domain.chat.service.ChatRedisService;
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
import org.springframework.messaging.simp.SimpMessageSendingOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ChatMessageReactionServiceTest {

    @Mock private ChatRoomRepository chatRoomRepository;
    @Mock private ChatRoomMemberRepository chatRoomMemberRepository;
    @Mock private ChatMessageRepository chatMessageRepository;
    @Mock private ChatMessageReactionRepository reactionRepository;
    @Mock private MemberRepository memberRepository;
    @Mock private ChatRedisService chatRedisService;
    @Mock private SimpMessageSendingOperations messagingTemplate;

    private ChatMessageReactionService reactionService;

    @BeforeEach
    void setUp() {
        reactionService = new ChatMessageReactionService(
                chatRoomRepository,
                chatRoomMemberRepository,
                chatMessageRepository,
                reactionRepository,
                memberRepository,
                chatRedisService,
                messagingTemplate
        );
    }

    @Test
    @DisplayName("안 B: 같은 사용자가 여러 이모지를 중복 추가하고 특정 이모지만 개별 취소할 수 있다")
    void toggleReaction_allowsMultipleEmojisAndCancelsOnlyMatching() {
        Member user = Member.builder().studentId("20260001").roles(List.of("ROLE_USER")).build();
        ReflectionTestUtils.setField(user, "id", 1L);
        ChatRoom room = ChatRoom.builder().title("방").maxCapacity(500).type(ChatRoomType.OPEN).creator(user).build();
        ReflectionTestUtils.setField(room, "id", 10L);
        ChatRoomMember membership = ChatRoomMember.builder().chatRoom(room).member(user).build();
        ChatMessage msg = ChatMessage.builder().id(500L).chatRoom(room).sender(user).senderNickname("유저").content("안녕").imageCount(0).build();

        when(chatRoomRepository.findById(10L)).thenReturn(Optional.of(room));
        when(memberRepository.findById(1L)).thenReturn(Optional.of(user));
        when(chatRoomMemberRepository.findByChatRoomAndMember(room, user)).thenReturn(Optional.of(membership));
        when(chatMessageRepository.findById(500L)).thenReturn(Optional.of(msg));

        ChatMessageReaction thumbs = ChatMessageReaction.builder().chatMessageId(500L).memberId(1L).emoji("👍").build();
        ChatMessageReaction heart = ChatMessageReaction.builder().chatMessageId(500L).memberId(1L).emoji("❤️").build();

        // 1. 👍 추가 (❤️는 이미 있는 상태로 가정 → 둘 다 반환)
        when(reactionRepository.findByChatMessageIdAndMemberIdAndEmoji(500L, 1L, "👍")).thenReturn(Optional.empty());
        when(reactionRepository.findAllByChatMessageId(500L)).thenReturn(List.of(heart, thumbs));

        List<ChatReactionSummaryDto> added = reactionService.toggleReaction(10L, 500L, "👍", 1L);
        assertThat(added).hasSize(2);
        assertThat(added).extracting(ChatReactionSummaryDto::getEmoji).containsExactly("❤️", "👍");
        assertThat(added).allMatch(ChatReactionSummaryDto::isReactedByMe);
        verify(reactionRepository).save(any(ChatMessageReaction.class));

        // 2. ❤️ 취소 → 👍만 남음
        when(reactionRepository.findByChatMessageIdAndMemberIdAndEmoji(500L, 1L, "❤️")).thenReturn(Optional.of(heart));
        when(reactionRepository.findAllByChatMessageId(500L)).thenReturn(List.of(thumbs));

        List<ChatReactionSummaryDto> removed = reactionService.toggleReaction(10L, 500L, "❤️", 1L);
        assertThat(removed).hasSize(1);
        assertThat(removed.get(0).getEmoji()).isEqualTo("👍");
        verify(reactionRepository).delete(heart);
    }

    @Test
    @DisplayName("허용되지 않은 이모지는 INVALID_INPUT 예외를 던진다")
    void toggleReaction_rejectsDisallowedEmoji() {
        assertThatThrownBy(() -> reactionService.toggleReaction(10L, 500L, "🔥", 1L))
                .isInstanceOf(MyException.class)
                .extracting("errorCode")
                .isEqualTo(MyErrorCode.INVALID_INPUT);
    }

    @Test
    @DisplayName("익명방 리액션 상세 조회는 익명 닉네임을 반환하고 fireId를 숨긴다")
    void getReactionDetails_anonymousRoomMasksFireIdAndOrdersByAllowedEmojis() {
        Member viewer = Member.builder().studentId("20260001").roles(List.of("ROLE_USER")).build();
        Member other = Member.builder().studentId("20260002").roles(List.of("ROLE_USER")).build();
        ReflectionTestUtils.setField(viewer, "id", 1L);
        ReflectionTestUtils.setField(viewer, "nickname", "뷰어");
        ReflectionTestUtils.setField(viewer, "fireId", 7L);
        ReflectionTestUtils.setField(other, "id", 2L);
        ReflectionTestUtils.setField(other, "nickname", "다른유저");
        ReflectionTestUtils.setField(other, "fireId", 9L);

        ChatRoom room = ChatRoom.builder()
                .title("익명방")
                .maxCapacity(500)
                .type(ChatRoomType.OPEN)
                .identityMode(ChatIdentityMode.ANONYMOUS)
                .isAnonymous(true)
                .creator(viewer)
                .build();
        ReflectionTestUtils.setField(room, "id", 10L);

        ChatRoomMember viewerMembership = ChatRoomMember.builder().chatRoom(room).member(viewer).build();
        ReflectionTestUtils.setField(viewerMembership, "id", 101L);
        viewerMembership.assignAnonymousNickname("익명1");

        ChatRoomMember otherMembership = ChatRoomMember.builder().chatRoom(room).member(other).build();
        ReflectionTestUtils.setField(otherMembership, "id", 102L);
        otherMembership.assignAnonymousNickname("익명2");

        ChatMessage msg = ChatMessage.builder().id(500L).chatRoom(room).sender(viewer).senderNickname("익명1").content("안녕").imageCount(0).build();
        ChatMessageReaction rThumbs = ChatMessageReaction.builder().chatMessageId(500L).memberId(2L).emoji("👍").build();
        ChatMessageReaction rHeart = ChatMessageReaction.builder().chatMessageId(500L).memberId(1L).emoji("❤️").build();

        when(chatRoomRepository.findById(10L)).thenReturn(Optional.of(room));
        when(memberRepository.findById(1L)).thenReturn(Optional.of(viewer));
        when(chatRoomMemberRepository.findByChatRoomAndMember(room, viewer)).thenReturn(Optional.of(viewerMembership));
        when(chatMessageRepository.findById(500L)).thenReturn(Optional.of(msg));
        when(reactionRepository.findAllByChatMessageId(500L)).thenReturn(List.of(rThumbs, rHeart));
        when(memberRepository.findAllById(any())).thenReturn(List.of(viewer, other));
        when(chatRoomMemberRepository.findAllByChatRoomAndMemberIdIn(eq(room), any())).thenReturn(List.of(viewerMembership, otherMembership));

        List<ChatMessageReactionDetailDto> details = reactionService.getReactionDetails(10L, 500L, 1L);

        assertThat(details).hasSize(2);
        assertThat(details.get(0).getEmoji()).isEqualTo("❤️");
        assertThat(details.get(0).getDisplayName()).isEqualTo("익명1");
        assertThat(details.get(0).getFireId()).isNull();
        assertThat(details.get(0).isMe()).isTrue();
        assertThat(details.get(0).getChatRoomMemberId()).isEqualTo(101L);

        assertThat(details.get(1).getEmoji()).isEqualTo("👍");
        assertThat(details.get(1).getDisplayName()).isEqualTo("익명2");
        assertThat(details.get(1).getFireId()).isNull();
        assertThat(details.get(1).isMe()).isFalse();
        assertThat(details.get(1).getChatRoomMemberId()).isEqualTo(102L);
    }

    @Test
    @DisplayName("실명방 리액션 상세 조회는 displayName과 fireId를 반환한다")
    void getReactionDetails_realNameRoomReturnsDisplayNameAndFireId() {
        Member viewer = Member.builder().studentId("20260001").roles(List.of("ROLE_USER")).build();
        ReflectionTestUtils.setField(viewer, "id", 1L);
        ReflectionTestUtils.setField(viewer, "nickname", "닉네임");
        ReflectionTestUtils.setField(viewer, "realName", "홍길동");
        ReflectionTestUtils.setField(viewer, "fireId", 5L);

        ChatRoom room = ChatRoom.builder()
                .title("실명방")
                .maxCapacity(500)
                .type(ChatRoomType.OPEN)
                .identityMode(ChatIdentityMode.REAL_NAME)
                .isAnonymous(false)
                .creator(viewer)
                .build();
        ReflectionTestUtils.setField(room, "id", 11L);

        ChatRoomMember viewerMembership = ChatRoomMember.builder().chatRoom(room).member(viewer).build();
        ReflectionTestUtils.setField(viewerMembership, "id", 201L);

        ChatMessage msg = ChatMessage.builder().id(501L).chatRoom(room).sender(viewer).senderNickname("홍길동").content("반가워요").imageCount(0).build();
        ChatMessageReaction rHeart = ChatMessageReaction.builder().chatMessageId(501L).memberId(1L).emoji("❤️").build();

        when(chatRoomRepository.findById(11L)).thenReturn(Optional.of(room));
        when(memberRepository.findById(1L)).thenReturn(Optional.of(viewer));
        when(chatRoomMemberRepository.findByChatRoomAndMember(room, viewer)).thenReturn(Optional.of(viewerMembership));
        when(chatMessageRepository.findById(501L)).thenReturn(Optional.of(msg));
        when(reactionRepository.findAllByChatMessageId(501L)).thenReturn(List.of(rHeart));
        when(memberRepository.findAllById(any())).thenReturn(List.of(viewer));
        when(chatRoomMemberRepository.findAllByChatRoomAndMemberIdIn(eq(room), any())).thenReturn(List.of(viewerMembership));

        List<ChatMessageReactionDetailDto> details = reactionService.getReactionDetails(11L, 501L, 1L);

        assertThat(details).hasSize(1);
        assertThat(details.get(0).getDisplayName()).isEqualTo(viewer.getDisplayName());
        assertThat(details.get(0).getFireId()).isEqualTo(5L);
        assertThat(details.get(0).isMe()).isTrue();
    }

    @Test
    @DisplayName("참여 중이 아닌 사용자가 리액션 상세를 조회하면 NOT_CHATROOM_MEMBER 예외를 던진다")
    void getReactionDetails_rejectsNonJoinedMember() {
        Member user = Member.builder().studentId("20260001").roles(List.of("ROLE_USER")).build();
        ReflectionTestUtils.setField(user, "id", 1L);
        ChatRoom room = ChatRoom.builder().title("방").maxCapacity(500).type(ChatRoomType.OPEN).creator(user).build();
        ReflectionTestUtils.setField(room, "id", 10L);
        ChatRoomMember leftMembership = ChatRoomMember.builder().chatRoom(room).member(user).build();
        ReflectionTestUtils.setField(leftMembership, "status", ChatMemberStatus.LEFT);

        when(chatRoomRepository.findById(10L)).thenReturn(Optional.of(room));
        when(memberRepository.findById(1L)).thenReturn(Optional.of(user));
        when(chatRoomMemberRepository.findByChatRoomAndMember(room, user)).thenReturn(Optional.of(leftMembership));

        assertThatThrownBy(() -> reactionService.getReactionDetails(10L, 500L, 1L))
                .isInstanceOf(MyException.class)
                .extracting("errorCode")
                .isEqualTo(MyErrorCode.NOT_CHATROOM_MEMBER);
    }

    @Test
    @DisplayName("공식 1:1 상담방 리액션 상세 조회에서 운영자(ROLE_ADMIN)는 운영자 닉네임만 표시되고 fireId가 null이다")
    void getReactionDetails_officialRoomHidesAdminFireId() {
        Member admin = Member.builder().studentId("20200018").roles(List.of("ROLE_ADMIN")).build();
        ReflectionTestUtils.setField(admin, "id", 1L);
        ReflectionTestUtils.setField(admin, "nickname", "관리자실명");
        ReflectionTestUtils.setField(admin, "fireId", 8L);

        ChatRoom room = ChatRoom.builder()
                .title("INTIP 운영자")
                .maxCapacity(10)
                .type(ChatRoomType.PERSONAL)
                .identityMode(ChatIdentityMode.REAL_NAME)
                .isOfficial(true)
                .creator(admin)
                .build();
        ReflectionTestUtils.setField(room, "id", 43L);

        ChatRoomMember adminMembership = ChatRoomMember.builder().chatRoom(room).member(admin).build();
        ReflectionTestUtils.setField(adminMembership, "id", 301L);

        ChatMessage msg = ChatMessage.builder().id(600L).chatRoom(room).sender(admin).senderNickname("운영자1").content("공지").imageCount(0).build();
        ChatMessageReaction rHeart = ChatMessageReaction.builder().chatMessageId(600L).memberId(1L).emoji("❤️").build();

        when(chatRoomRepository.findById(43L)).thenReturn(Optional.of(room));
        when(memberRepository.findById(1L)).thenReturn(Optional.of(admin));
        when(chatRoomMemberRepository.findByChatRoomAndMember(room, admin)).thenReturn(Optional.of(adminMembership));
        when(chatMessageRepository.findById(600L)).thenReturn(Optional.of(msg));
        when(reactionRepository.findAllByChatMessageId(600L)).thenReturn(List.of(rHeart));
        when(memberRepository.findAllById(any())).thenReturn(List.of(admin));
        when(chatRoomMemberRepository.findAllByChatRoomAndMemberIdIn(eq(room), any())).thenReturn(List.of(adminMembership));
        when(chatRedisService.getOrAssignAdminNickname(43L, 1L)).thenReturn("운영자1");

        List<ChatMessageReactionDetailDto> details = reactionService.getReactionDetails(43L, 600L, 1L);

        assertThat(details).hasSize(1);
        assertThat(details.get(0).getDisplayName()).isEqualTo("운영자1");
        assertThat(details.get(0).getFireId()).isNull();
    }
}
