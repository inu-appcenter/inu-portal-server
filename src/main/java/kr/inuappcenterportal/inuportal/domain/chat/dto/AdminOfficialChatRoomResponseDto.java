package kr.inuappcenterportal.inuportal.domain.chat.dto;

import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatRoom;
import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatRoomAutoJoinRule;
import kr.inuappcenterportal.inuportal.domain.chat.enums.AutoJoinTargetType;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatIdentityMode;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatRoomStatus;
import lombok.Builder;

import java.time.LocalDateTime;

@Builder
public record AdminOfficialChatRoomResponseDto(
        Long roomId,
        String title,
        String description,
        ChatIdentityMode identityMode,
        ChatRoomStatus status,
        int maxCapacity,
        int currentParticipants,
        AutoJoinTargetType targetType,
        String targetValue,
        String targetAdmissionYear,
        boolean autoJoinEnabled,
        boolean discoverable,
        LocalDateTime startsAt,
        LocalDateTime endsAt,
        LocalDateTime createDate
) {
    public static AdminOfficialChatRoomResponseDto of(ChatRoomAutoJoinRule rule, int currentParticipants) {
        ChatRoom room = rule.getChatRoom();
        return AdminOfficialChatRoomResponseDto.builder()
                .roomId(room.getId())
                .title(room.getTitle())
                .description(room.getDescription())
                .identityMode(room.getResolvedIdentityMode())
                .status(room.getStatus())
                .maxCapacity(room.getMaxCapacity())
                .currentParticipants(currentParticipants)
                .targetType(rule.getTargetType())
                .targetValue(rule.getTargetValue())
                .targetAdmissionYear(rule.getTargetAdmissionYear())
                .autoJoinEnabled(rule.isAutoJoinEnabled())
                .discoverable(rule.isDiscoverable())
                .startsAt(rule.getStartsAt())
                .endsAt(rule.getEndsAt())
                .createDate(room.getCreateDate())
                .build();
    }
}
