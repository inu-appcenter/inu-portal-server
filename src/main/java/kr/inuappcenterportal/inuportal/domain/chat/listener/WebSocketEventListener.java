package kr.inuappcenterportal.inuportal.domain.chat.listener;

import kr.inuappcenterportal.inuportal.domain.chat.config.ChatSessionRegistry;
import kr.inuappcenterportal.inuportal.domain.chat.service.ChatRoomService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;

@Slf4j
@Component
@RequiredArgsConstructor
public class WebSocketEventListener {

    private final ChatRoomService chatRoomService;
    private final ChatSessionRegistry chatSessionRegistry;

    @EventListener
    public void handleWebSocketDisconnectListener(SessionDisconnectEvent event) {
        StompHeaderAccessor headerAccessor = StompHeaderAccessor.wrap(event.getMessage());
        ChatSessionRegistry.DrainResult drainResult = chatSessionRegistry.drainAllRooms(headerAccessor);
        if (drainResult.memberId() == null || drainResult.roomIds().isEmpty()) {
            return;
        }

        String sessionId = headerAccessor.getSessionId();
        for (Long roomId : drainResult.roomIds()) {
            log.info("[WebSocket] Session Disconnected: Member {} left Room {} (session={})",
                    drainResult.memberId(), roomId, sessionId);
            chatRoomService.exitChatRoom(roomId, drainResult.memberId(), sessionId);
        }
    }
}
