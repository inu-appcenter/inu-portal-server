package kr.inuappcenterportal.inuportal.chat;

import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatMessage;
import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatMessageReaction;
import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatRoom;
import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatRoomMember;
import kr.inuappcenterportal.inuportal.domain.chat.dto.ChatReactionSummaryDto;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatRoomType;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatMessageReactionRepository;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatMessageRepository;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatRoomMemberRepository;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatRoomRepository;
import kr.inuappcenterportal.inuportal.domain.chat.service.ChatMessageReactionService;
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
}
