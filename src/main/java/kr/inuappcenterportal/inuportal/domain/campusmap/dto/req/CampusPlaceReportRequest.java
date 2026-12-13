package kr.inuappcenterportal.inuportal.domain.campusmap.dto.req;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
public class CampusPlaceReportRequest {

    private Integer revisionVersion;

    @NotBlank(message = "신고 사유를 입력해주세요.")
    @Size(max = 300, message = "신고 사유는 300자 이하로 입력해주세요.")
    private String reason;
}
