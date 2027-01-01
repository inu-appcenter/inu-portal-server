package kr.inuappcenterportal.inuportal.domain.chat.dto;

import jakarta.validation.constraints.NotNull;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatIdentityMode;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.List;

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

    // FRESHMAN_YEAR일 때 필수, ALL_COLLEGES/ALL_DEPARTMENTS일 때는 선택(입학년도 교집합 필터)
    private Integer admissionYear;

    private ChatIdentityMode identityMode = ChatIdentityMode.REAL_NAME;

    private Integer maxCapacity;

    private String titleTemplate;

    private String descriptionTemplate;

    private List<String> selectedTargetValues;

    private Boolean autoJoinEnabled;

    private Boolean discoverable;
}
