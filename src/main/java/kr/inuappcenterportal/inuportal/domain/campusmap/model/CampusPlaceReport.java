package kr.inuappcenterportal.inuportal.domain.campusmap.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import kr.inuappcenterportal.inuportal.global.model.BaseTimeEntity;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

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

    @Builder
    public CampusPlaceReport(
            Long placeId,
            Integer revisionVersion,
            String reason,
            Long reporterId,
            String reporterNickname
    ) {
        this.placeId = placeId;
        this.revisionVersion = revisionVersion;
        this.reason = reason;
        this.reporterId = reporterId;
        this.reporterNickname = reporterNickname;
    }
}
