package kr.inuappcenterportal.inuportal.domain.dataverify.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 인천대학교 공식 캠퍼스맵(739) 공개 JSON POST API 클라이언트.
 */
@Slf4j
@Component
public class InuCampusMapApiClient {

    public static final String BASE_URL = "https://www.inu.ac.kr";
    public static final String REFERER_URL = BASE_URL + "/inu/739/subview.do";
    private static final String LIST_URL_TEMPLATE = BASE_URL + "/campusMap/inu/%s/artclList.do";
    private static final String DETAIL_URL_TEMPLATE = BASE_URL + "/campusMap/inu/%s/artclDetailView.do";

    private static final Pattern NUMERIC_ID_PATTERN = Pattern.compile("^\\d+$");
    private static final Pattern BF_PATTERN = Pattern.compile("^BF0*(\\d+)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern FL_PATTERN = Pattern.compile("^FL0*(\\d+)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern RF_PATTERN = Pattern.compile("^RF\\d*$", Pattern.CASE_INSENSITIVE);
    private static final Pattern B_KR_PATTERN = Pattern.compile("^B0*(\\d+)층$");
    private static final Pattern F_KR_PATTERN = Pattern.compile("^0*(\\d+)층$");

    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;

    public InuCampusMapApiClient(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5_000);
        factory.setReadTimeout(15_000);
        this.restTemplate = new RestTemplate(factory);
    }

    public List<OfficialPlaceSummary> fetchPlaceList(String ctgrSeq) {
        String safeCtgrSeq = requireNumericId(ctgrSeq, "ctgrSeq");
        String url = String.format(LIST_URL_TEMPLATE, safeCtgrSeq);
        HttpEntity<String> entity = new HttpEntity<>("findWord=", createHeaders());
        ResponseEntity<String> response = restTemplate.postForEntity(url, entity, String.class);
        String body = response.getBody();
        if (body == null || body.isBlank()) {
            return List.of();
        }
        try {
            JsonNode root = objectMapper.readTree(body);
            JsonNode arrayNode = root.isArray() ? root : findFirstArray(root);
            if (arrayNode == null || !arrayNode.isArray()) {
                log.warn("official_campus_map_list_unexpected_format ctgrSeq={}", ctgrSeq);
                return List.of();
            }
            List<OfficialPlaceSummary> results = new ArrayList<>();
            for (JsonNode node : arrayNode) {
                results.add(objectMapper.treeToValue(node, OfficialPlaceSummary.class));
            }
            return results;
        } catch (Exception e) {
            throw new IllegalStateException("공식 캠퍼스맵 목록 JSON 파싱 실패 (ctgrSeq=" + ctgrSeq + "): " + e.getMessage(), e);
        }
    }

    public OfficialPlaceDetail fetchPlaceDetail(String artclSeq) {
        String safeArtclSeq = requireNumericId(artclSeq, "artclSeq");
        String url = String.format(DETAIL_URL_TEMPLATE, safeArtclSeq);
        HttpEntity<String> entity = new HttpEntity<>("", createHeaders());
        ResponseEntity<String> response = restTemplate.postForEntity(url, entity, String.class);
        String body = response.getBody();
        if (body == null || body.isBlank()) {
            return null;
        }
        try {
            JsonNode root = objectMapper.readTree(body);
            if (root.isObject() && !root.has("artclNm") && root.has("data") && root.get("data").isObject()) {
                root = root.get("data");
            }
            return objectMapper.treeToValue(root, OfficialPlaceDetail.class);
        } catch (Exception e) {
            throw new IllegalStateException("공식 캠퍼스맵 상세 JSON 파싱 실패 (artclSeq=" + artclSeq + "): " + e.getMessage(), e);
        }
    }

    public static List<Map<String, Object>> parseFacilityFloors(String facilityHtml) {
        if (facilityHtml == null || facilityHtml.isBlank()) {
            return List.of();
        }
        Document doc = Jsoup.parseBodyFragment(facilityHtml);
        Elements dts = doc.select("dt");
        List<Map<String, Object>> floors = new ArrayList<>();

        for (Element dt : dts) {
            String rawFloor = dt.text().trim();
            String floorLabel = normalizeFloorLabel(rawFloor);
            if (floorLabel.isEmpty()) {
                continue;
            }
            Element dd = dt.nextElementSibling();
            if (dd == null || !"dd".equalsIgnoreCase(dd.tagName())) {
                continue;
            }
            List<Map<String, Object>> rooms = new ArrayList<>();
            for (Element li : dd.select("li")) {
                Element span = li.selectFirst("span");
                String roomNo = span != null ? span.text().trim() : "";
                String roomName;
                if (span != null) {
                    Element cloned = li.clone();
                    Element clonedSpan = cloned.selectFirst("span");
                    if (clonedSpan != null) {
                        clonedSpan.remove();
                    }
                    roomName = cloned.text().trim();
                } else {
                    roomName = li.text().trim();
                }
                if (roomNo.isEmpty() && roomName.isEmpty()) {
                    continue;
                }
                Map<String, Object> roomEntry = new LinkedHashMap<>();
                roomEntry.put("room", roomNo);
                roomEntry.put("name", roomName);
                rooms.add(roomEntry);
            }
            if (!rooms.isEmpty()) {
                Map<String, Object> floorEntry = new LinkedHashMap<>();
                floorEntry.put("floor", floorLabel);
                floorEntry.put("rooms", rooms);
                floors.add(floorEntry);
            }
        }
        return floors;
    }

    public static Map<String, List<String>> parseAedLocationsByBuilding(String html) {
        if (html == null || html.isBlank()) {
            return Map.of();
        }
        Document doc = Jsoup.parseBodyFragment(html);
        Map<String, List<String>> result = new LinkedHashMap<>();
        for (Element dt : doc.select("dt")) {
            String buildingLabel = dt.text().trim();
            if (buildingLabel.isEmpty()) {
                continue;
            }
            Element dd = dt.nextElementSibling();
            if (dd == null || !"dd".equalsIgnoreCase(dd.tagName())) {
                continue;
            }
            List<String> locations = result.computeIfAbsent(buildingLabel, k -> new ArrayList<>());
            for (Element li : dd.select("li")) {
                String text = li.text().trim();
                if (!text.isEmpty() && !locations.contains(text)) {
                    locations.add(text);
                }
            }
        }
        result.entrySet().removeIf(e -> e.getValue().isEmpty());
        return result;
    }

    public static String normalizeFloorLabel(String rawFloor) {
        if (rawFloor == null) {
            return "";
        }
        String trimmed = rawFloor.trim();
        if (trimmed.isEmpty()) {
            return "";
        }
        Matcher bfMatcher = BF_PATTERN.matcher(trimmed);
        if (bfMatcher.matches()) {
            return "B" + bfMatcher.group(1);
        }
        Matcher bKrMatcher = B_KR_PATTERN.matcher(trimmed);
        if (bKrMatcher.matches()) {
            return "B" + bKrMatcher.group(1);
        }
        Matcher flMatcher = FL_PATTERN.matcher(trimmed);
        if (flMatcher.matches()) {
            return flMatcher.group(1) + "F";
        }
        Matcher fKrMatcher = F_KR_PATTERN.matcher(trimmed);
        if (fKrMatcher.matches()) {
            return fKrMatcher.group(1) + "F";
        }
        if (RF_PATTERN.matcher(trimmed).matches()) {
            return "옥상";
        }
        return trimmed;
    }

    public static String normalizeImageUrl(String imgPath) {
        if (imgPath == null) {
            return null;
        }
        String trimmed = imgPath.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            return trimmed;
        }
        if (trimmed.startsWith("/")) {
            return BASE_URL + trimmed;
        }
        return BASE_URL + "/" + trimmed;
    }

    public static String stripHtmlText(String html) {
        if (html == null || html.isBlank()) {
            return null;
        }
        String text = Jsoup.parseBodyFragment(html).text().trim();
        return text.isEmpty() ? null : text;
    }

    private static String requireNumericId(String raw, String fieldName) {
        if (raw == null || !NUMERIC_ID_PATTERN.matcher(raw.trim()).matches()) {
            throw new IllegalArgumentException("유효하지 않은 " + fieldName + " 값입니다: " + raw);
        }
        return raw.trim();
    }

    private HttpHeaders createHeaders() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);
        headers.set("X-Requested-With", "XMLHttpRequest");
        headers.set("Referer", REFERER_URL);
        headers.set("User-Agent", "INTIP-CampusMapSync/1.0");
        return headers;
    }

    private JsonNode findFirstArray(JsonNode root) {
        if (root == null || !root.isObject()) {
            return null;
        }
        for (JsonNode child : root) {
            if (child.isArray()) {
                return child;
            }
        }
        return null;
    }

    @Getter
    @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class OfficialPlaceSummary {
        private String artclSeq;
        private String ctgrSeq;
        private String ctgrType;
        private String artclNm;
        private String latitude;
        private String longitude;
    }

    @Getter
    @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class OfficialPlaceDetail {
        private String ctgrNm;
        private String imgPath;
        private String artclNm;
        private String artclPlc;
        private String telno;
        private String artclCn;
        private String facilityCn;
    }
}
