package kr.inuappcenterportal.inuportal.chat;

import kr.inuappcenterportal.inuportal.domain.chat.config.ChatSessionRegistry;
import kr.inuappcenterportal.inuportal.domain.chat.config.StompHandler;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatMemberStatus;
import kr.inuappcenterportal.inuportal.domain.chat.listener.WebSocketEventListener;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatRoomMemberRepository;
import kr.inuappcenterportal.inuportal.domain.chat.service.ChatRedisService;
import kr.inuappcenterportal.inuportal.domain.chat.service.ChatRoomService;
import kr.inuappcenterportal.inuportal.global.config.TokenProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ChatSessionRegistryAndStompHandlerTest {

    @Mock private TokenProvider tokenProvider;
    @Mock private ChatRoomMemberRepository chatRoomMemberRepository;
    @Mock private ChatRedisService chatRedisService;
    @Mock private ChatRoomService chatRoomService;
    @Mock private MessageChannel channel;

    private ChatSessionRegistry chatSessionRegistry;
    private StompHandler stompHandler;
    private WebSocketEventListener webSocketEventListener;

    @BeforeEach
    void setUp() {
        chatSessionRegistry = new ChatSessionRegistry();
        stompHandler = new StompHandler(tokenProvider, chatRoomMemberRepository, chatSessionRegistry, chatRedisService);
        ReflectionTestUtils.setField(stompHandler, "chatRoomService", chatRoomService);
        webSocketEventListener = new WebSocketEventListener(chatRoomService, chatSessionRegistry);
    }

    private Message<byte[]> createStompMessage(
            StompCommand command,
            String sessionId,
            String subscriptionId,
            String destination,
            Long memberId,
            Map<String, Object> sessionAttributes
    ) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(command);
        accessor.setSessionId(sessionId);
        accessor.setSubscriptionId(subscriptionId);
        accessor.setDestination(destination);
        accessor.setSessionAttributes(sessionAttributes);
        accessor.setUser(new UsernamePasswordAuthenticationToken(String.valueOf(memberId), null, List.of()));
        accessor.setLeaveMutable(true);
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }

    @Test
    @DisplayName("메인 채널과 /read 채널 동시 구독 시 enterChatRoom은 1회만 호출되고 /read 해제 시 퇴장하지 않는다")
    void subscribeMainAndRead_entersOnce_andUnsubscribeReadDoesNotExit() {
        Map<String, Object> sessionAttrs = new HashMap<>();
        when(chatRoomMemberRepository.existsByChatRoomIdAndMemberIdAndStatus(10L, 1L, ChatMemberStatus.JOINED))
                .thenReturn(true);

        stompHandler.preSend(createStompMessage(StompCommand.SUBSCRIBE, "sess-1", "sub-main", "/sub/room/10", 1L, sessionAttrs), channel);
        stompHandler.preSend(createStompMessage(StompCommand.SUBSCRIBE, "sess-1", "sub-read", "/sub/room/10/read", 1L, sessionAttrs), channel);

        verify(chatRoomService, times(1)).enterChatRoom(10L, 1L, "sess-1");

        // /read 구독 해제 시 exitChatRoom 호출되지 않아야 함
        stompHandler.preSend(createStompMessage(StompCommand.UNSUBSCRIBE, "sess-1", "sub-read", null, 1L, sessionAttrs), channel);
        verify(chatRoomService, never()).exitChatRoom(anyLong(), anyLong(), anyString());

        // 메인 구독 해제 시 exitChatRoom 1회 호출
        stompHandler.preSend(createStompMessage(StompCommand.UNSUBSCRIBE, "sess-1", "sub-main", null, 1L, sessionAttrs), channel);
        verify(chatRoomService, times(1)).exitChatRoom(10L, 1L, "sess-1");
    }

    @Test
    @DisplayName("SessionDisconnectEvent 발생 시 세션이 구독하던 모든 방에서 exitChatRoom이 호출된다")
    void disconnect_drainsAllSubscribedRooms() {
        Map<String, Object> sessionAttrs = new HashMap<>();
        when(chatRoomMemberRepository.existsByChatRoomIdAndMemberIdAndStatus(10L, 1L, ChatMemberStatus.JOINED))
                .thenReturn(true);
        when(chatRoomMemberRepository.existsByChatRoomIdAndMemberIdAndStatus(20L, 1L, ChatMemberStatus.JOINED))
                .thenReturn(true);

        stompHandler.preSend(createStompMessage(StompCommand.SUBSCRIBE, "sess-multi", "sub-1", "/sub/room/10", 1L, sessionAttrs), channel);
        stompHandler.preSend(createStompMessage(StompCommand.SUBSCRIBE, "sess-multi", "sub-2", "/sub/room/10/read", 1L, sessionAttrs), channel);
        stompHandler.preSend(createStompMessage(StompCommand.SUBSCRIBE, "sess-multi", "sub-3", "/sub/room/20", 1L, sessionAttrs), channel);

        StompHeaderAccessor disconnectAccessor = StompHeaderAccessor.create(StompCommand.DISCONNECT);
        disconnectAccessor.setSessionId("sess-multi");
        disconnectAccessor.setSessionAttributes(sessionAttrs);
        Message<byte[]> disconnectMsg = MessageBuilder.createMessage(new byte[0], disconnectAccessor.getMessageHeaders());

        webSocketEventListener.handleWebSocketDisconnectListener(
                new SessionDisconnectEvent(this, disconnectMsg, "sess-multi", CloseStatus.NORMAL)
        );

        verify(chatRoomService, times(1)).exitChatRoom(10L, 1L, "sess-multi");
        verify(chatRoomService, times(1)).exitChatRoom(20L, 1L, "sess-multi");
    }

    @Test
    @DisplayName("HEARTBEAT 수신 시 활성 방의 Redis 세션 TTL을 갱신한다")
    void heartbeat_refreshesActiveRoomSessions() {
        Map<String, Object> sessionAttrs = new HashMap<>();
        when(chatRoomMemberRepository.existsByChatRoomIdAndMemberIdAndStatus(10L, 1L, ChatMemberStatus.JOINED))
                .thenReturn(true);
        stompHandler.preSend(createStompMessage(StompCommand.SUBSCRIBE, "sess-hb", "sub-1", "/sub/room/10", 1L, sessionAttrs), channel);

        StompHeaderAccessor hbAccessor = StompHeaderAccessor.createForHeartbeat();
        hbAccessor.setSessionId("sess-hb");
        hbAccessor.setSessionAttributes(sessionAttrs);
        hbAccessor.setLeaveMutable(true);
        Message<byte[]> hbMsg = MessageBuilder.createMessage(new byte[0], hbAccessor.getMessageHeaders());

        stompHandler.preSend(hbMsg, channel);

        verify(chatRedisService, times(1)).refreshUserSession(10L, 1L, "sess-hb");
        assert hbAccessor.getMessageType() == SimpMessageType.HEARTBEAT;
    }
}
