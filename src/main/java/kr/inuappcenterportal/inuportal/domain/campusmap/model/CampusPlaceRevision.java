package kr.inuappcenterportal.inuportal.domain.campusmap.model;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import kr.inuappcenterportal.inuportal.domain.campusmap.converter.JsonDiffListConverter;
import kr.inuappcenterportal.inuportal.domain.campusmap.converter.JsonMapConverter;
import kr.inuappcenterportal.inuportal.domain.campusmap.enums.RevisionActionType;
import kr.inuappcenterportal.inuportal.global.model.BaseTimeEntity;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(
        name = "campus_place_revision",
        indexes = {
                @Index(name = "idx_campus_place_revision_place_version", columnList = "place_id, version")
        }
)
public class CampusPlaceRevision extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "place_id", nullable = false)
    private Long placeId;

    @Column(nullable = false)
    private Integer version;

    @Enumerated(EnumType.STRING)
    @Column(name = "action_type", nullable = false, length = 20)
    private RevisionActionType actionType;

    @Column(name = "rolled_back_from_version")
    private Integer rolledBackFromVersion;

    @Convert(converter = JsonMapConverter.class)
    @Column(columnDefinition = "TEXT", nullable = false)
    private Map<String, Object> snapshot = new LinkedHashMap<>();

    @Convert(converter = JsonDiffListConverter.class)
    @Column(columnDefinition = "TEXT", nullable = false)
    private List<Map<String, Object>> diff = new ArrayList<>();

    @Column(name = "edit_summary", nullable = false, length = 200)
    private String editSummary;

    @Column(name = "author_id")
    private Long authorId;

    @Column(name = "author_nickname", nullable = false, length = 60)
    private String authorNickname;

    @Builder
    public CampusPlaceRevision(
            Long placeId,
            Integer version,
            RevisionActionType actionType,
            Integer rolledBackFromVersion,
            Map<String, Object> snapshot,
            List<Map<String, Object>> diff,
            String editSummary,
            Long authorId,
            String authorNickname
    ) {
        this.placeId = placeId;
        this.version = version;
        this.actionType = actionType;
        this.rolledBackFromVersion = rolledBackFromVersion;
        this.snapshot = snapshot != null ? new LinkedHashMap<>(snapshot) : new LinkedHashMap<>();
        this.diff = diff != null ? new ArrayList<>(diff) : new ArrayList<>();
        this.editSummary = editSummary;
        this.authorId = authorId;
        this.authorNickname = authorNickname;
    }
}
