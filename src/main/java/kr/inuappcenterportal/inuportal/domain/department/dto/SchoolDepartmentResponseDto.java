package kr.inuappcenterportal.inuportal.domain.department.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import kr.inuappcenterportal.inuportal.domain.department.enums.Department;
import kr.inuappcenterportal.inuportal.domain.department.model.SchoolDepartment;

public record SchoolDepartmentResponseDto(
        @Schema(description = "학과 코드", example = "0000832")
        String code,

        @Schema(description = "학과명", example = "IBE전공")
        String name,

        @Schema(description = "학과 공지 제공 여부", example = "true")
        boolean noticeAvailable,

        @Schema(description = "화면 표시용 단과대 이름(학교 홈페이지 기준). 강의 검색의 collegeName 값으로 쓰지 않는다. "
                + "연계전공·교양처럼 소속 단과대가 없으면 null",
                example = "동북아국제통상물류학부", nullable = true)
        String displayCollegeName
) {
    public static SchoolDepartmentResponseDto from(SchoolDepartment schoolDepartment) {
        Department department = schoolDepartment.getResolvedNoticeDepartment();
        return new SchoolDepartmentResponseDto(
                schoolDepartment.getCode(),
                schoolDepartment.getName(),
                department != null && department.isServiceAvailable(),
                department != null ? department.getDisplayCollegeName() : null
        );
    }
}
