package kr.inuappcenterportal.inuportal.domain.campusmap.model;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import kr.inuappcenterportal.inuportal.domain.campusmap.converter.JsonMapConverter;
import kr.inuappcenterportal.inuportal.domain.campusmap.converter.JsonStringListConverter;
import kr.inuappcenterportal.inuportal.domain.campusmap.enums.CampusPlaceCategory;
import kr.inuappcenterportal.inuportal.domain.campusmap.enums.CampusPlaceStatus;
import kr.inuappcenterportal.inuportal.domain.campusmap.enums.CampusType;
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
@Table(name = "campus_place")
public class CampusPlace extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "legacy_key", unique = true, length = 150)
    private String legacyKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private CampusPlaceCategory category;

    @Enumerated(EnumType.STRING)
    @Column(length = 20, columnDefinition = "VARCHAR(20)")
    private CampusType campus;

    @Column(name = "sub_category", length = 40)
    private String subCategory;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(name = "location_label", nullable = false, length = 100)
    private String locationLabel;

    @Column(name = "room_number", length = 40)
    private String roomNumber;

    @Column(nullable = false)
    private Double latitude;

    @Column(nullable = false)
    private Double longitude;

    @Convert(converter = JsonMapConverter.class)
    @Column(columnDefinition = "TEXT")
    private Map<String, Object> attributes = new LinkedHashMap<>();

    @Column(columnDefinition = "TEXT")
    private String note;

    @Convert(converter = JsonStringListConverter.class)
    @Column(name = "image_urls", columnDefinition = "TEXT")
    private List<String> imageUrls = new ArrayList<>();

    @Column(name = "current_version", nullable = false)
    private Integer currentVersion;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private CampusPlaceStatus status;

    @Column(name = "last_editor_id")
    private Long lastEditorId;

    @Column(name = "last_editor_nickname", length = 60)
    private String lastEditorNickname;

    @Builder
    public CampusPlace(
            String legacyKey,
            CampusPlaceCategory category,
            CampusType campus,
            String subCategory,
            String name,
            String locationLabel,
            String roomNumber,
            Double latitude,
            Double longitude,
            Map<String, Object> attributes,
            String note,
            List<String> imageUrls,
            Integer currentVersion,
            CampusPlaceStatus status,
            Long lastEditorId,
            String lastEditorNickname
    ) {
        this.legacyKey = legacyKey;
        this.category = category;
        this.campus = campus;
        this.subCategory = subCategory;
        this.name = name;
        this.locationLabel = locationLabel;
        this.roomNumber = roomNumber;
        this.latitude = latitude;
        this.longitude = longitude;
        this.attributes = attributes != null ? new LinkedHashMap<>(attributes) : new LinkedHashMap<>();
        this.note = note != null ? note : "";
        this.imageUrls = imageUrls != null ? new ArrayList<>(imageUrls) : new ArrayList<>();
        this.currentVersion = currentVersion != null ? currentVersion : 1;
        this.status = status != null ? status : CampusPlaceStatus.ACTIVE;
        this.lastEditorId = lastEditorId;
        this.lastEditorNickname = lastEditorNickname;
    }

    public void applyUpdate(
            CampusPlaceCategory category,
            CampusType campus,
            String subCategory,
            String name,
            String locationLabel,
            String roomNumber,
            Double latitude,
            Double longitude,
            Map<String, Object> attributes,
            String note,
            List<String> imageUrls,
            CampusPlaceStatus status,
            Long editorId,
            String editorNickname
    ) {
        this.category = category;
        this.campus = campus;
        this.subCategory = subCategory;
        this.name = name;
        this.locationLabel = locationLabel;
        this.roomNumber = roomNumber;
        this.latitude = latitude;
        this.longitude = longitude;
        this.attributes = attributes != null ? new LinkedHashMap<>(attributes) : new LinkedHashMap<>();
        this.note = note != null ? note : "";
        this.imageUrls = imageUrls != null ? new ArrayList<>(imageUrls) : new ArrayList<>();
        this.status = status != null ? status : CampusPlaceStatus.ACTIVE;
        this.currentVersion = this.currentVersion + 1;
        this.lastEditorId = editorId;
        this.lastEditorNickname = editorNickname;
    }

    public void archive(Long editorId, String editorNickname) {
        this.status = CampusPlaceStatus.ARCHIVED;
        this.currentVersion = this.currentVersion + 1;
        this.lastEditorId = editorId;
        this.lastEditorNickname = editorNickname;
    }

    public void restore(Long editorId, String editorNickname) {
        this.status = CampusPlaceStatus.ACTIVE;
        this.currentVersion = this.currentVersion + 1;
        this.lastEditorId = editorId;
        this.lastEditorNickname = editorNickname;
    }
}
