package kr.inuappcenterportal.inuportal.domain.campusmap.dto.req;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
public class CampusPlaceRollbackRequest {

    @NotNull(message = "기준 버전(baseVersion)은 필수입니다.")
    private Integer baseVersion;

    @NotNull(message = "되돌릴 버전(targetVersion)은 필수입니다.")
    @Min(value = 1, message = "버전은 1 이상이어야 합니다.")
    private Integer targetVersion;

    @Size(max = 200, message = "되돌리기 사유는 200자 이하로 입력해주세요.")
    private String editSummary;
}
