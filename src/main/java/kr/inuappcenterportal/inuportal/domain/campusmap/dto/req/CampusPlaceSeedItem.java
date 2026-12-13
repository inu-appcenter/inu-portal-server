package kr.inuappcenterportal.inuportal.domain.campusmap.dto.req;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import kr.inuappcenterportal.inuportal.domain.campusmap.enums.CampusPlaceCategory;
import kr.inuappcenterportal.inuportal.domain.campusmap.enums.CampusType;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

@Getter
@NoArgsConstructor
public class CampusPlaceSeedItem {

    @NotBlank(message = "legacyKey는 필수입니다.")
    private String legacyKey;

    @NotNull(message = "카테고리는 필수입니다.")
    private CampusPlaceCategory category;

    private CampusType campus;
    private String subCategory;

    @NotBlank(message = "장소 이름은 필수입니다.")
    private String name;

    @NotBlank(message = "위치 표기는 필수입니다.")
    private String locationLabel;

    private String roomNumber;

    @NotNull(message = "위도는 필수입니다.")
    private Double latitude;

    @NotNull(message = "경도는 필수입니다.")
    private Double longitude;

    private Map<String, Object> attributes;
    private String note;
    private List<String> imageUrls;
}
