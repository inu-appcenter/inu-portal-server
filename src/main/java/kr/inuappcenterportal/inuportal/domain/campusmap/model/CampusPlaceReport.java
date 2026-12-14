package kr.inuappcenterportal.inuportal.domain.campusmap.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import kr.inuappcenterportal.inuportal.domain.campusmap.enums.CampusPlaceReportStatus;
import kr.inuappcenterportal.inuportal.global.model.BaseTimeEntity;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "campus_place_report")
public class CampusPlaceReport extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "place_id", nullable = false)
    private Long placeId;

    @Column(name = "revision_version")
    private Integer revisionVersion;

    @Column(nullable = false, length = 300)
    private String reason;

    @Column(name = "reporter_id")
    private Long reporterId;

    @Column(name = "reporter_nickname", nullable = false, length = 60)
    private String reporterNickname;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private CampusPlaceReportStatus status = CampusPlaceReportStatus.PENDING;

    @Column(name = "handled_by_id")
    private Long handledById;

    @Column(name = "handled_by_nickname", length = 60)
    private String handledByNickname;

    @Column(name = "handled_at")
    private LocalDateTime handledAt;

    @Builder
    public CampusPlaceReport(
            Long placeId,
            Integer revisionVersion,
            String reason,
            Long reporterId,
            String reporterNickname,
            CampusPlaceReportStatus status
    ) {
        this.placeId = placeId;
        this.revisionVersion = revisionVersion;
        this.reason = reason;
        this.reporterId = reporterId;
        this.reporterNickname = reporterNickname;
        this.status = status != null ? status : CampusPlaceReportStatus.PENDING;
    }

    public void handle(CampusPlaceReportStatus status, Long adminId, String adminNickname) {
        this.status = status;
        this.handledById = adminId;
        this.handledByNickname = adminNickname;
        this.handledAt = LocalDateTime.now();
    }
}
