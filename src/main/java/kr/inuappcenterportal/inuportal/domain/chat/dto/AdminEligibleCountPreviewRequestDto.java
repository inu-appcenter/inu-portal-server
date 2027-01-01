package kr.inuappcenterportal.inuportal.domain.chat.dto;

import jakarta.validation.constraints.NotNull;
import kr.inuappcenterportal.inuportal.domain.chat.enums.AutoJoinTargetType;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
public class AdminEligibleCountPreviewRequestDto {
    @NotNull(message = "자동참여 대상 유형은 필수입니다.")
    private AutoJoinTargetType targetType;

    private String targetValue;

    private String targetAdmissionYear;
}
