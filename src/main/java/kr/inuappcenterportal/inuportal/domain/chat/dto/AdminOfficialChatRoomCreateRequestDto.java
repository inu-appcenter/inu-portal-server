package kr.inuappcenterportal.inuportal.domain.chat.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import kr.inuappcenterportal.inuportal.domain.chat.enums.AutoJoinTargetType;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatIdentityMode;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Getter
@NoArgsConstructor
public class AdminOfficialChatRoomCreateRequestDto {
    @NotBlank(message = "채팅방 제목은 필수입니다.")
    private String title;

    private String description;

    @Min(value = 2, message = "최대 참여 인원은 최소 2명 이상이어야 합니다.")
    @Max(value = 5000, message = "최대 참여 인원은 5000명 이하이어야 합니다.")
    private int maxCapacity = 500;

    @NotNull(message = "표시 정체성 모드는 필수입니다.")
    private ChatIdentityMode identityMode;

    @NotNull(message = "자동참여 대상 유형은 필수입니다.")
    private AutoJoinTargetType targetType;

    private String targetValue;

    private String targetAdmissionYear;

    private boolean autoJoinEnabled = true;

    private boolean discoverable = false;

    private LocalDateTime startsAt;

    private LocalDateTime endsAt;
}
