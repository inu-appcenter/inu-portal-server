package kr.inuappcenterportal.inuportal.domain.campusmap;

import kr.inuappcenterportal.inuportal.domain.campusmap.enums.CampusPlaceCategory;
import kr.inuappcenterportal.inuportal.domain.campusmap.enums.CampusPlaceStatus;
import kr.inuappcenterportal.inuportal.domain.campusmap.enums.CampusType;
import kr.inuappcenterportal.inuportal.domain.campusmap.model.CampusPlace;
import kr.inuappcenterportal.inuportal.domain.campusmap.service.CampusPlaceDiffCalculator;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class CampusPlaceDiffCalculatorTest {

    private final CampusPlaceDiffCalculator calculator = new CampusPlaceDiffCalculator();

    @Test
    void snapshotAndCalculateDiffDetectsTopLevelAttributesAndImageChanges() {
        CampusPlace beforePlace = CampusPlace.builder()
                .category(CampusPlaceCategory.CAFE)
                .campus(CampusType.SONGDO)
                .subCategory("카페")
                .name("복지회관 카페")
                .locationLabel("11호관 복지회관 1층")
                .latitude(37.375)
                .longitude(126.633)
                .attributes(Map.of("bedCount", "0", "departments", List.of("학생복지")))
                .note("평일 09:00-18:00")
                .imageUrls(List.of("/api/campus-map/places/1/images/100"))
                .currentVersion(1)
                .status(CampusPlaceStatus.ACTIVE)
                .build();

        CampusPlace afterPlace = CampusPlace.builder()
                .category(CampusPlaceCategory.CAFE)
                .campus(CampusType.SONGDO)
                .subCategory("카페")
                .name("복지회관 카페 (리뉴얼)")
                .locationLabel("11호관 복지회관 1층")
                .latitude(37.375)
                .longitude(126.633)
                .attributes(Map.of("bedCount", "2", "departments", List.of("학생복지")))
                .note("평일 08:30-19:00")
                .imageUrls(List.of("/api/campus-map/places/1/images/200"))
                .currentVersion(2)
                .status(CampusPlaceStatus.ACTIVE)
                .build();

        Map<String, Object> before = calculator.toSnapshot(beforePlace);
        Map<String, Object> after = calculator.toSnapshot(afterPlace);
        List<Map<String, Object>> diffs = calculator.calculateDiff(before, after);

        assertThat(diffs)
                .extracting(item -> item.get("field"))
                .containsExactlyInAnyOrder("name", "note", "imageUrls", "attributes.bedCount");
    }

    @Test
    void calculateDiffReturnsEmptyListWhenSnapshotsMatch() {
        CampusPlace place = CampusPlace.builder()
                .category(CampusPlaceCategory.BUILDING)
                .campus(CampusType.SONGDO)
                .name("정보기술대학")
                .locationLabel("7호관")
                .latitude(37.374)
                .longitude(126.634)
                .attributes(Map.of("departments", List.of("컴퓨터공학부")))
                .note("")
                .imageUrls(List.of())
                .currentVersion(1)
                .status(CampusPlaceStatus.ACTIVE)
                .build();

        Map<String, Object> snapshot = calculator.toSnapshot(place);
        assertThat(calculator.calculateDiff(snapshot, snapshot)).isEmpty();
    }
}
