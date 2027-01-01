package kr.inuappcenterportal.inuportal.domain.chat.dto;

public record AdminChatRoomPresetPreviewItemDto(
        String targetValue,
        String targetLabel,
        String title,
        String description,
        int eligibleCount,
        boolean alreadyExists
) {
}
