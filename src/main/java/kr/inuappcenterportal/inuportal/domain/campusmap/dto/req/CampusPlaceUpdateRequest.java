package kr.inuappcenterportal.inuportal.domain.campusmap.dto.req;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import kr.inuappcenterportal.inuportal.domain.campusmap.enums.CampusPlaceCategory;
import kr.inuappcenterportal.inuportal.domain.campusmap.enums.CampusType;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

@Getter
@NoArgsConstructor
public class CampusPlaceUpdateRequest {

    @NotNull(message = "기준 버전(baseVersion)은 필수입니다.")
    private Integer baseVersion;

    @NotNull(message = "카테고리는 필수입니다.")
    private CampusPlaceCategory category;

    private CampusType campus;

    @Size(max = 40, message = "세부 카테고리는 40자 이하로 입력해주세요.")
    private String subCategory;

    @NotBlank(message = "장소 이름은 필수입니다.")
    @Size(max = 100, message = "장소 이름은 100자 이하로 입력해주세요.")
    private String name;

    @NotBlank(message = "위치 표기는 필수입니다.")
    @Size(max = 100, message = "위치 표기는 100자 이하로 입력해주세요.")
    private String locationLabel;

    @Size(max = 40, message = "호실은 40자 이하로 입력해주세요.")
    private String roomNumber;

    @NotNull(message = "위도는 필수입니다.")
    private Double latitude;

    @NotNull(message = "경도는 필수입니다.")
    private Double longitude;

    private Map<String, Object> attributes;

    private String note;

    private List<String> imageUrls;

    @NotBlank(message = "수정 사유는 필수입니다.")
    @Size(max = 200, message = "수정 사유는 200자 이하로 입력해주세요.")
    private String editSummary;
}
