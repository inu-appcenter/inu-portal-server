package kr.inuappcenterportal.inuportal.domain.chat.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum AutoJoinTargetType {
    ALL("전체 회원"),
    FRESHMAN("신입생"),
    ADMISSION_YEAR("입학년도"),
    COLLEGE("단과대학"),
    SCHOOL_DEPARTMENT("학과");

    private final String description;
}
