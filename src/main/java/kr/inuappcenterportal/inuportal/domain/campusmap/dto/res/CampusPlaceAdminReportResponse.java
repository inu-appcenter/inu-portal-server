package kr.inuappcenterportal.inuportal.domain.campusmap.dto.res;

import kr.inuappcenterportal.inuportal.domain.campusmap.enums.CampusPlaceReportStatus;
import kr.inuappcenterportal.inuportal.domain.campusmap.enums.CampusPlaceStatus;
import kr.inuappcenterportal.inuportal.domain.campusmap.model.CampusPlace;
import kr.inuappcenterportal.inuportal.domain.campusmap.model.CampusPlaceReport;
import lombok.Builder;
import lombok.Getter;

import java.time.LocalDateTime;

@Getter
@Builder
public class CampusPlaceAdminReportResponse {
    private Long id;
    private Long placeId;
    private String placeName;
    private String locationLabel;
    private CampusPlaceStatus placeStatus;
    private Integer currentPlaceVersion;
    private Integer revisionVersion;
    private String reason;
    private CampusPlaceReportStatus status;
    private String reporterNickname;
    private String handledByNickname;
    private LocalDateTime handledAt;
    private LocalDateTime createdAt;

    public static CampusPlaceAdminReportResponse of(CampusPlaceReport report, CampusPlace place) {
        return CampusPlaceAdminReportResponse.builder()
                .id(report.getId())
                .placeId(report.getPlaceId())
                .placeName(place != null ? place.getName() : "(삭제됨)")
                .locationLabel(place != null ? place.getLocationLabel() : "")
                .placeStatus(place != null ? place.getStatus() : null)
                .currentPlaceVersion(place != null ? place.getCurrentVersion() : null)
                .revisionVersion(report.getRevisionVersion())
                .reason(report.getReason())
                .status(report.getStatus())
                .reporterNickname(report.getReporterNickname())
                .handledByNickname(report.getHandledByNickname())
                .handledAt(report.getHandledAt())
                .createdAt(report.getCreateDate())
                .build();
    }
}
