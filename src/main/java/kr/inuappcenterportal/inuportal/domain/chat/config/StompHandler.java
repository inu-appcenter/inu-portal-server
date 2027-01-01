package kr.inuappcenterportal.inuportal.domain.chat.config;

import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatMemberStatus;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatRoomMemberRepository;
import kr.inuappcenterportal.inuportal.domain.chat.service.ChatRedisService;
import kr.inuappcenterportal.inuportal.domain.chat.service.ChatRoomService;
import kr.inuappcenterportal.inuportal.global.config.TokenProvider;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import java.util.Set;

@Slf4j
@Component
@RequiredArgsConstructor
@Order(Ordered.HIGHEST_PRECEDENCE + 99)
public class StompHandler implements ChannelInterceptor {

    private final TokenProvider tokenProvider;
    private final ChatRoomMemberRepository chatRoomMemberRepository;
    private final ChatSessionRegistry chatSessionRegistry;
    private final ChatRedisService chatRedisService;

    @Autowired
    @Lazy
    private ChatRoomService chatRoomService;

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null) {
            return message;
        }

        StompCommand command = accessor.getCommand();

        if (StompCommand.CONNECT.equals(command)) {
            handleConnect(accessor);
        } else if (StompCommand.SUBSCRIBE.equals(command)) {
            handleSubscribe(accessor);
        } else if (StompCommand.UNSUBSCRIBE.equals(command)) {
            handleUnsubscribe(accessor);
        } else if (StompCommand.SEND.equals(command) || SimpMessageType.HEARTBEAT.equals(accessor.getMessageType())) {
            refreshActiveSessions(accessor);
        }

        return message;
    }

    private void handleConnect(StompHeaderAccessor accessor) {
        String token = accessor.getFirstNativeHeader("Auth");

        if (token != null && token.startsWith("Bearer ")) {
            token = token.substring(7);
        }

        if (token != null && tokenProvider.validateToken(token)) {
            Authentication authentication = tokenProvider.getAuthentication(token);
            accessor.setUser(authentication);
            try {
                chatSessionRegistry.storeMemberId(accessor, Long.parseLong(authentication.getName()));
            } catch (NumberFormatException ignored) {
                log.warn("[STOMP] 숫자 형식이 아닌 사용자 식별자: {}", authentication.getName());
            }
            log.info("웹소켓 연결 성공: 사용자={}", authentication.getName());
        } else {
            log.error("웹소켓 인증 실패: 유효하지 않은 토큰이거나 인증 헤더가 누락되었습니다.");
            throw new AccessDeniedException("유효하지 않은 토큰입니다.");
        }
    }

    private void handleSubscribe(StompHeaderAccessor accessor) {
        ChatSessionRegistry.ParsedDestination parsed = chatSessionRegistry.parseRoomDestination(accessor.getDestination());
        if (parsed == null) {
            return;
        }

        Long roomId = parsed.roomId();
        Long memberId = chatSessionRegistry.getMemberId(accessor);

        boolean isMember = chatRoomMemberRepository.existsByChatRoomIdAndMemberIdAndStatus(
                roomId, memberId, ChatMemberStatus.JOINED);
        if (!isMember) {
            log.warn("[STOMP] 권한 없는 구독 시도 차단: Member {}, Room {}", memberId, roomId);
            throw new AccessDeniedException("해당 채팅방에 참여할 권한이 없습니다.");
        }

        boolean shouldEnterRoom = chatSessionRegistry.registerSubscription(
                accessor, memberId, accessor.getSubscriptionId(), roomId, parsed.readChannel());
        if (shouldEnterRoom) {
            chatRoomService.enterChatRoom(roomId, memberId, accessor.getSessionId());
            log.info("[STOMP] 구독 감지로 접속 활성화: Member {} -> Room {} (session={})",
                    memberId, roomId, accessor.getSessionId());
        }
    }

    private void handleUnsubscribe(StompHeaderAccessor accessor) {
        ChatSessionRegistry.UnregisterResult result = chatSessionRegistry.unregisterSubscription(
                accessor, accessor.getSubscriptionId());
        if (result != null && result.shouldExitRoom()) {
            chatRoomService.exitChatRoom(result.roomId(), result.memberId(), accessor.getSessionId());
            log.info("[STOMP] 구독 해제 감지로 접속 비활성화: Member {} -> Room {} (session={})",
                    result.memberId(), result.roomId(), accessor.getSessionId());
        }
    }

    private void refreshActiveSessions(StompHeaderAccessor accessor) {
        Long memberId = chatSessionRegistry.getStoredMemberIdOrNull(accessor);
        if (memberId == null) {
            return;
        }
        Set<Long> activeRoomIds = chatSessionRegistry.getActiveRoomIds(accessor);
        String sessionId = accessor.getSessionId();
        for (Long roomId : activeRoomIds) {
            chatRedisService.refreshUserSession(roomId, memberId, sessionId);
        }
    }
}
