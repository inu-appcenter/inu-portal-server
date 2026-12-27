package kr.inuappcenterportal.inuportal.domain.dataverify.client;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class InuCampusMapApiClientTest {

    @Test
    void parseFacilityFloors_parsesBasementAndUpperFloors() {
        String html = """
                <dl>
                  <dt>BF01</dt>
                  <dd><ul><li><span>B101</span>종합상황실</li><li><span>B102</span>기계&amp;전기실</li></ul></dd>
                  <dt>FL01</dt>
                  <dd><ul><li><span>101</span>행정실</li><li><span> </span> </li></ul></dd>
                  <dt>RF01</dt>
                  <dd><ul><li><span></span>옥상정원</li></ul></dd>
                </dl>
                """;

        List<Map<String, Object>> floors = InuCampusMapApiClient.parseFacilityFloors(html);

        assertThat(floors).hasSize(3);
        assertThat(floors.get(0).get("floor")).isEqualTo("B1");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> b1Rooms = (List<Map<String, Object>>) floors.get(0).get("rooms");
        assertThat(b1Rooms).hasSize(2);
        assertThat(b1Rooms.get(0)).containsEntry("room", "B101").containsEntry("name", "종합상황실");
        assertThat(b1Rooms.get(1)).containsEntry("room", "B102").containsEntry("name", "기계&전기실");

        assertThat(floors.get(1).get("floor")).isEqualTo("1F");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> f1Rooms = (List<Map<String, Object>>) floors.get(1).get("rooms");
        assertThat(f1Rooms).hasSize(1);
        assertThat(f1Rooms.get(0)).containsEntry("room", "101").containsEntry("name", "행정실");

        assertThat(floors.get(2).get("floor")).isEqualTo("옥상");
    }

    @Test
    void parseFacilityFloors_handlesBlankAndInvalidInput() {
        assertThat(InuCampusMapApiClient.parseFacilityFloors(null)).isEmpty();
        assertThat(InuCampusMapApiClient.parseFacilityFloors("   ")).isEmpty();
        assertThat(InuCampusMapApiClient.parseFacilityFloors("<p>호실 정보 없음</p>")).isEmpty();
    }

    @Test
    void normalizeImageUrl_resolvesRelativeAndPreservesAbsolute() {
        assertThat(InuCampusMapApiClient.normalizeImageUrl("/sites/inu/atchmnfl/campusMap/a.jpg"))
                .isEqualTo("https://www.inu.ac.kr/sites/inu/atchmnfl/campusMap/a.jpg");
        assertThat(InuCampusMapApiClient.normalizeImageUrl("https://www.inu.ac.kr/a.jpg"))
                .isEqualTo("https://www.inu.ac.kr/a.jpg");
        assertThat(InuCampusMapApiClient.normalizeImageUrl("   ")).isNull();
    }

    @Test
    void normalizeFloorLabel_normalizesKnownCodesAndKeepsUnknown() {
        assertThat(InuCampusMapApiClient.normalizeFloorLabel("BF02")).isEqualTo("B2");
        assertThat(InuCampusMapApiClient.normalizeFloorLabel("B01층")).isEqualTo("B1");
        assertThat(InuCampusMapApiClient.normalizeFloorLabel("FL12")).isEqualTo("12F");
        assertThat(InuCampusMapApiClient.normalizeFloorLabel("01층")).isEqualTo("1F");
        assertThat(InuCampusMapApiClient.normalizeFloorLabel("03층")).isEqualTo("3F");
        assertThat(InuCampusMapApiClient.normalizeFloorLabel("RF01")).isEqualTo("옥상");
        assertThat(InuCampusMapApiClient.normalizeFloorLabel("옥탑")).isEqualTo("옥탑");
        assertThat(InuCampusMapApiClient.normalizeFloorLabel("PH1")).isEqualTo("PH1");
    }

    @Test
    void parseAedLocationsByBuilding_parsesAllCampuses() {
        String html = """
                <dl><dt>1호관 대학본부</dt><dd><ul><li><span></span>지하 1층</li><li><span></span>5층</li><li><span></span>5층</li></ul></dd></dl>
                <dl><dt>제물포캠퍼스 성지관</dt><dd><ul><li><span></span>1층</li></ul></dd></dl>
                <dl><dt>빈항목</dt><dd><ul><li><span></span> </li></ul></dd></dl>
                """;

        Map<String, List<String>> parsed = InuCampusMapApiClient.parseAedLocationsByBuilding(html);

        assertThat(parsed).hasSize(2);
        assertThat(parsed.get("1호관 대학본부")).containsExactly("지하 1층", "5층");
        assertThat(parsed.get("제물포캠퍼스 성지관")).containsExactly("1층");
    }
}
