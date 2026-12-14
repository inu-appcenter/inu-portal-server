package kr.inuappcenterportal.inuportal.domain.campusmap.dto.req;

import jakarta.validation.constraints.NotNull;
import kr.inuappcenterportal.inuportal.domain.campusmap.enums.CampusPlaceReportStatus;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
public class CampusPlaceReportHandleRequest {

    @NotNull(message = "신고 처리 상태는 필수입니다.")
    private CampusPlaceReportStatus status;
}
