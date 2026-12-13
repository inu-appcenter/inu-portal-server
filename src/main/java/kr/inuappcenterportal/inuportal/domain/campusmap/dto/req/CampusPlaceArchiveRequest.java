package kr.inuappcenterportal.inuportal.domain.campusmap.dto.req;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
public class CampusPlaceArchiveRequest {

    @NotNull(message = "기준 버전(baseVersion)은 필수입니다.")
    private Integer baseVersion;

    @Size(max = 200, message = "삭제 사유는 200자 이하로 입력해주세요.")
    private String editSummary;
}
