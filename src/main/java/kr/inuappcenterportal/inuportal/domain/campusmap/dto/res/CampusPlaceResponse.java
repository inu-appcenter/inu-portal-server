package kr.inuappcenterportal.inuportal.domain.campusmap.dto.res;

import kr.inuappcenterportal.inuportal.domain.campusmap.enums.CampusPlaceCategory;
import kr.inuappcenterportal.inuportal.domain.campusmap.enums.CampusPlaceStatus;
import kr.inuappcenterportal.inuportal.domain.campusmap.enums.CampusType;
import kr.inuappcenterportal.inuportal.domain.campusmap.model.CampusPlace;
import lombok.Builder;
import lombok.Getter;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Getter
@Builder
public class CampusPlaceResponse {
    private Long id;
    private String legacyKey;
    private CampusPlaceCategory category;
    private CampusType campus;
    private String subCategory;
    private String name;
    private String locationLabel;
    private String roomNumber;
    private Double latitude;
    private Double longitude;
    private Map<String, Object> attributes;
    private String note;
    private List<String> imageUrls;
    private List<CampusPlaceDepartmentResponse> departments;
    private Integer currentVersion;
    private CampusPlaceStatus status;
    private String lastEditorNickname;
    private LocalDateTime updatedAt;

    public static CampusPlaceResponse from(CampusPlace place) {
        return from(place, List.of());
    }

    public static CampusPlaceResponse from(
            CampusPlace place,
            List<CampusPlaceDepartmentResponse> departments
    ) {
        return CampusPlaceResponse.builder()
                .id(place.getId())
                .legacyKey(place.getLegacyKey())
                .category(place.getCategory())
                .campus(place.getCampus())
                .subCategory(place.getSubCategory())
                .name(place.getName())
                .locationLabel(place.getLocationLabel())
                .roomNumber(place.getRoomNumber())
                .latitude(place.getLatitude())
                .longitude(place.getLongitude())
                .attributes(place.getAttributes())
                .note(place.getNote())
                .imageUrls(place.getImageUrls())
                .departments(departments != null ? departments : List.of())
                .currentVersion(place.getCurrentVersion())
                .status(place.getStatus())
                .lastEditorNickname(place.getLastEditorNickname())
                .updatedAt(place.getModifiedDate())
                .build();
    }
}
