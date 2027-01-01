package kr.inuappcenterportal.inuportal.domain.chat.controller;

import kr.inuappcenterportal.inuportal.domain.chat.dto.ChatMessageRequestDto;
import kr.inuappcenterportal.inuportal.domain.chat.service.ChatRoomService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;

@Slf4j
@Controller
@RequiredArgsConstructor
public class ChatController {

    private final ChatRoomService chatRoomService;

    @MessageMapping("/message")
    public void message(ChatMessageRequestDto messageDto, Authentication authentication) {
        Long memberId = Long.parseLong(authentication.getName());
        chatRoomService.sendMessage(messageDto, memberId);
    }
}
