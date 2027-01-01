package kr.inuappcenterportal.inuportal.domain.firebase.dto;

import lombok.Builder;

@Builder
public record ChatPushPayload(
        String title,
        String body,
        String senderName,
        String rawMessage,
        Long chatRoomId,
        boolean isGroup,
        boolean isMuted,
        long sentAt,
        Integer badgeCount
) {
}
