package kr.inuappcenterportal.inuportal.domain.chat.dto;

import jakarta.validation.constraints.NotNull;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatIdentityMode;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
public class AdminChatRoomPresetRequestDto {
    public enum PresetType {
        FRESHMAN_YEAR,
        ALL_COLLEGES,
        ALL_DEPARTMENTS
    }

    @NotNull(message = "프리셋 유형은 필수입니다.")
    private PresetType presetType;

    // FRESHMAN_YEAR일 때 필수 (예: 2027)
    private Integer admissionYear;

    private ChatIdentityMode identityMode = ChatIdentityMode.REAL_NAME;

    private Integer maxCapacity;
}
