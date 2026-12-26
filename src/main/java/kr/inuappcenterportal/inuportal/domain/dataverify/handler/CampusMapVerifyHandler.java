package kr.inuappcenterportal.inuportal.domain.dataverify.handler;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import kr.inuappcenterportal.inuportal.domain.campusmap.dto.req.CampusPlaceArchiveRequest;
import kr.inuappcenterportal.inuportal.domain.campusmap.dto.req.CampusPlaceCreateRequest;
import kr.inuappcenterportal.inuportal.domain.campusmap.dto.req.CampusPlaceUpdateRequest;
import kr.inuappcenterportal.inuportal.domain.campusmap.enums.CampusPlaceCategory;
import kr.inuappcenterportal.inuportal.domain.campusmap.enums.CampusPlaceStatus;
import kr.inuappcenterportal.inuportal.domain.campusmap.enums.CampusType;
import kr.inuappcenterportal.inuportal.domain.campusmap.model.CampusPlace;
import kr.inuappcenterportal.inuportal.domain.campusmap.model.CampusPlaceAttributeKeys;
import kr.inuappcenterportal.inuportal.domain.campusmap.repository.CampusPlaceRepository;
import kr.inuappcenterportal.inuportal.domain.campusmap.service.CampusPlaceService;
import kr.inuappcenterportal.inuportal.domain.dataverify.enums.DataProposalAction;
import kr.inuappcenterportal.inuportal.domain.dataverify.model.DataProposal;
import kr.inuappcenterportal.inuportal.domain.member.model.Member;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 캠퍼스맵 도메인용 검증 핸들러.
 * phone은 CampusPlace.attributes 맵(CampusPlaceAttributeKeys.PHONE)에 저장하고,
 * sourceUrl은 도메인 모델 오염 방지를 위해 DataProposal과 CampusPlaceRevision.editSummary에만 기록한다.
 */
@Component
@RequiredArgsConstructor
public class CampusMapVerifyHandler implements DataVerifyHandler {

    public static final String DOMAIN = "CAMPUS_MAP";
    public static final String AI_EDITOR_NICKNAME = "횃불이 AI";
    public static final String RECOMMENDATION_FIELD = "recommendation";

    private static final Set<CampusPlaceCategory> VERIFIABLE_CATEGORIES = Set.of(
            CampusPlaceCategory.RESTROOM,
            CampusPlaceCategory.CAFE,
            CampusPlaceCategory.RESTAURANT,
            CampusPlaceCategory.CONVENIENCE_STORE,
            CampusPlaceCategory.TUMBLER,
            CampusPlaceCategory.ETC
    );
    private static final Pattern BUILDING_NO_PATTERN = Pattern.compile("(\\d+(?:-\\d+)?호관)");

    private final CampusPlaceRepository placeRepository;
    private final CampusPlaceService campusPlaceService;
    private final ObjectMapper objectMapper;

    @Override
    public String domain() {
        return DOMAIN;
    }

    @Override
    public Map<String, Object> itemSchema() {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("category", Map.of(
                "type", "string",
                "enum", List.of("RESTROOM", "CAFE", "RESTAURANT", "CONVENIENCE_STORE", "TUMBLER", "ETC")
        ));
        properties.put("name", Map.of("type", "string", "minLength", 1, "maxLength", 100));
        properties.put("locationLabel", Map.of("type", "string", "minLength", 1, "maxLength", 100));
        properties.put("roomNumber", Map.of("type", List.of("string", "null"), "maxLength", 40));
        properties.put("phone", Map.of("type", List.of("string", "null"), "maxLength", 40));
        properties.put("buildingHint", Map.of("type", List.of("string", "null"), "maxLength", 60));
        properties.put(RECOMMENDATION_FIELD, Map.of(
                "type", "string",
                "enum", List.of("APPLY_PROPOSED", "KEEP_CURRENT", "NEEDS_REVIEW")
        ));

        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("required", List.of("category", "name", "locationLabel", RECOMMENDATION_FIELD));
        schema.put("properties", properties);
        schema.put("additionalProperties", false);
        return schema;
    }

    @Override
    public String instructions() {
        return "인천대학교 공식 웹페이지와 최신 공지·외부 공식 사이트(생협 등)를 확인해 캠퍼스맵 항목(currentItems)과 대조하세요.\n"
                + "1. 대상은 비건물 카테고리(RESTROOM, CAFE, RESTAURANT, CONVENIENCE_STORE, TUMBLER, ETC)입니다. 건물(BUILDING) 본체·층별 호실·대표 전화·좌표는 공식 캠퍼스맵(739) 자동 동기화로 별도 관리하므로 제외하고, 서점·은행·우체국·안경점·미용실 등 비관리 업종도 제외하세요.\n"
                + "   참고: RESTROOM 카테고리는 화장실이 아니라 학생 휴게실(여자휴게실·남자휴게실·남녀공용 휴게실)입니다. 화장실로 오해해 삭제(ARCHIVE) 또는 수정 제안하지 마세요.\n"
                + "2. 출처 우선순위: 최신 입점·폐점·이전·리모델링 공지 > 공식 안내 페이지(/inu/642/subview.do, /gradpadm/5740/subview.do, inucoop.com 등). 게시일(published_at)이 더 최신인 출처를 우선하세요.\n"
                + "3. 기존 항목(currentItems)의 명칭, 위치(locationLabel), 호실(roomNumber), 전화번호(phone)가 달라졌으면 UPDATE를 제안하세요.\n"
                + "4. 폐점·대체 확인: 이전 상호로 검색 결과가 없거나 오래된 글만 나오면 옛 상호를 반복 검색하지 말고 해당 건물의 최신 공식 입점/복지시설 목록(/inu/642/subview.do, inucoop.com 등)을 확인하세요. 기존 항목이 그 건물의 공식 입점 목록에서 빠져 있으면 ARCHIVE(또는 같은 위치의 신규 매장으로 대체되었으면 UPDATE)를 제안하고, quote에는 해당 건물의 현재 공식 목록 줄을 그대로 인용하세요.\n"
                + "   단, /inu/642/subview.do와 inucoop.com은 식당·카페·편의점 목록이므로 원래 등재되지 않는 RESTROOM(학생 휴게실)과 TUMBLER(텀블러 세척기)는 해당 목록에 없다는 이유만으로 ARCHIVE 제안하지 마세요(명시적인 철거·폐쇄 공지가 있을 때만 ARCHIVE).\n"
                + "5. 영문·악센트 상호는 한글 표기(예: Café Dream↔카페드림, CAFÉ-ING↔카페잉, PALGONG TEA↔팔공티, Grazie↔그라찌에)도 함께 검색해 대조하세요.\n"
                + "6. currentItems에 없는 신규 시설·매장은 CREATE로 제안하고, buildingHint에 호관명(예: '11호관', '29호관')을 적으세요.\n"
                + "7. recommendation 판정 규칙:\n"
                + "   - APPLY_PROPOSED: 최신 공식 출처 간 모순이 없고 변경·신규 근거가 명확한 경우\n"
                + "   - KEEP_CURRENT: 공식 페이지가 구버전이거나 반영 지연일 가능성이 높아 기존 값 유지가 더 타당한 경우\n"
                + "   - NEEDS_REVIEW: 출처 간 상호·호실·운영상태가 충돌하거나 근거가 불충분해 관리자 직접 확인이 필요한 경우\n"
                + "8. 기존 값과 완전히 동일하고 충돌도 없는 항목은 제안하지 마세요.";
    }

    @Override
    public List<Map<String, Object>> loadCurrentItems() {
        return placeRepository.findAllByStatusOrderByIdAsc(CampusPlaceStatus.ACTIVE)
                .stream()
                .filter(p -> VERIFIABLE_CATEGORIES.contains(p.getCategory()))
                .map(this::toSnapshot)
                .toList();
    }

    @Override
    public void applyProposal(Member admin, DataProposal proposal, Map<String, Object> overrideValue) {
        Map<String, Object> merged = mergeValues(proposal.getProposedValueJson(), overrideValue);
        // recommendation은 검토 보조 메타데이터이므로 캠퍼스맵 도메인 필드/attributes에 섞이지 않도록 제거한다.
        merged.remove(RECOMMENDATION_FIELD);
        String summary = buildEditSummary(proposal);
        // 실제 승인 관리자는 data_proposal에 기록하고, 캠퍼스맵 이력/편집자 표기는 AI 명의로 통일한다.
        Member aiAuthor = Member.builder()
                .studentId(AI_EDITOR_NICKNAME)
                .roles(List.of("ROLE_ADMIN"))
                .build();

        if (proposal.getActionType() == DataProposalAction.CREATE) {
            applyCreate(aiAuthor, merged, summary);
            return;
        }

        Long placeId = proposal.getTargetEntityId();
        if (placeId == null) {
            throw new IllegalArgumentException("UPDATE/ARCHIVE 제안에 targetEntityId가 없습니다.");
        }
        CampusPlace place = placeRepository.findById(placeId)
                .orElseThrow(() -> new IllegalArgumentException("대상 캠퍼스맵 장소를 찾을 수 없습니다: " + placeId));

        if (proposal.getActionType() == DataProposalAction.ARCHIVE) {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("baseVersion", place.getCurrentVersion());
            payload.put("editSummary", summary);
            CampusPlaceArchiveRequest req = objectMapper.convertValue(payload, CampusPlaceArchiveRequest.class);
            campusPlaceService.archivePlace(aiAuthor, place.getId(), req);
            return;
        }

        applyUpdate(aiAuthor, place, merged, summary);
    }

    private void applyCreate(Member admin, Map<String, Object> values, String summary) {
        String name = requiredStringWithMax(values, "name", 100);
        String locationLabel = requiredStringWithMax(values, "locationLabel", 100);
        String roomNumber = optionalStringWithMax(values.get("roomNumber"), "roomNumber", 40);
        String phone = optionalStringWithMax(values.get("phone"), "phone", 40);
        CampusPlaceCategory category = values.get("category") != null
                ? parseCategoryStrict(values.get("category"))
                : CampusPlaceCategory.CAFE;
        Double lat = parseCoordinate(values.get("latitude"), "latitude", -90.0, 90.0);
        Double lng = parseCoordinate(values.get("longitude"), "longitude", -180.0, 180.0);

        CampusPlace building = null;
        if (lat == null || lng == null) {
            String hint = stringOrNull(values.get("buildingHint"));
            building = findMatchingBuilding(hint != null ? hint : locationLabel);
            if (building == null) {
                throw new IllegalArgumentException("신규 장소 좌표를 결정할 건물을 찾지 못했습니다. overrideValue에 latitude/longitude를 지정해주세요.");
            }
            lat = building.getLatitude();
            lng = building.getLongitude();
        }

        CampusType campus = values.get("campus") != null
                ? parseCampusStrict(values.get("campus"))
                : (building != null ? building.getCampus() : CampusType.SONGDO);
        Map<String, Object> attrs = new LinkedHashMap<>();
        if (phone != null) {
            attrs.put(CampusPlaceAttributeKeys.PHONE, phone);
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("category", category.name());
        payload.put("campus", campus != null ? campus.name() : null);
        payload.put("subCategory", defaultSubCategory(category));
        payload.put("name", name);
        payload.put("locationLabel", locationLabel);
        payload.put("roomNumber", roomNumber);
        payload.put("latitude", lat);
        payload.put("longitude", lng);
        payload.put("attributes", attrs);
        payload.put("note", "");
        payload.put("imageUrls", List.of());
        payload.put("editSummary", summary);

        CampusPlaceCreateRequest req = objectMapper.convertValue(payload, CampusPlaceCreateRequest.class);
        campusPlaceService.createPlace(admin, req);
    }

    private void applyUpdate(Member admin, CampusPlace place, Map<String, Object> values, String summary) {
        Map<String, Object> attrs = place.getAttributes() != null
                ? new LinkedHashMap<>(place.getAttributes())
                : new LinkedHashMap<>();
        if (values.containsKey("phone")) {
            String phone = optionalStringWithMax(values.get("phone"), "phone", 40);
            if (phone != null) {
                attrs.put(CampusPlaceAttributeKeys.PHONE, phone);
            } else {
                attrs.remove(CampusPlaceAttributeKeys.PHONE);
            }
        }

        CampusPlaceCategory category = values.get("category") != null
                ? parseCategoryStrict(values.get("category"))
                : place.getCategory();
        String name = values.containsKey("name") && stringOrNull(values.get("name")) != null
                ? optionalStringWithMax(values.get("name"), "name", 100)
                : place.getName();
        String locationLabel = values.containsKey("locationLabel") && stringOrNull(values.get("locationLabel")) != null
                ? optionalStringWithMax(values.get("locationLabel"), "locationLabel", 100)
                : place.getLocationLabel();
        String roomNumber = values.containsKey("roomNumber")
                ? optionalStringWithMax(values.get("roomNumber"), "roomNumber", 40)
                : place.getRoomNumber();
        Double lat = parseCoordinate(values.get("latitude"), "latitude", -90.0, 90.0);
        Double lng = parseCoordinate(values.get("longitude"), "longitude", -180.0, 180.0);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("baseVersion", place.getCurrentVersion());
        payload.put("category", category.name());
        payload.put("campus", place.getCampus() != null ? place.getCampus().name() : null);
        payload.put("subCategory", place.getSubCategory());
        payload.put("name", name);
        payload.put("locationLabel", locationLabel);
        payload.put("roomNumber", roomNumber);
        payload.put("latitude", lat != null ? lat : place.getLatitude());
        payload.put("longitude", lng != null ? lng : place.getLongitude());
        List<String> imageUrls = place.getImageUrls();
        if (values.containsKey("imageUrls") && values.get("imageUrls") instanceof List<?> rawImages) {
            List<String> parsedImages = rawImages.stream()
                    .filter(String.class::isInstance)
                    .map(String.class::cast)
                    .map(String::trim)
                    .filter(s -> s.startsWith("http://") || s.startsWith("https://") || (s.startsWith("/") && !s.startsWith("//")))
                    .toList();
            if (!parsedImages.isEmpty()) {
                imageUrls = parsedImages;
            }
        }

        payload.put("attributes", attrs);
        payload.put("note", place.getNote());
        payload.put("imageUrls", imageUrls);
        payload.put("editSummary", summary);

        CampusPlaceUpdateRequest req = objectMapper.convertValue(payload, CampusPlaceUpdateRequest.class);
        campusPlaceService.updatePlace(admin, place.getId(), req);
    }

    private CampusPlace findMatchingBuilding(String hint) {
        if (hint == null || hint.isBlank()) {
            return null;
        }
        String normalizedHint = hint.replace(" ", "");
        Matcher matcher = BUILDING_NO_PATTERN.matcher(normalizedHint);
        String buildingNo = matcher.find() ? matcher.group(1) : null;

        List<CampusPlace> buildings = placeRepository.findAllByStatusOrderByIdAsc(CampusPlaceStatus.ACTIVE)
                .stream()
                .filter(p -> p.getCategory() == CampusPlaceCategory.BUILDING)
                .toList();

        if (buildingNo != null) {
            for (CampusPlace b : buildings) {
                String loc = b.getLocationLabel() != null ? b.getLocationLabel().replace(" ", "") : "";
                if (loc.equals(buildingNo) || loc.startsWith(buildingNo)) {
                    return b;
                }
            }
        }
        if (normalizedHint.length() >= 2) {
            for (CampusPlace b : buildings) {
                String bName = b.getName() != null ? b.getName().replace(" ", "") : "";
                if (!bName.isEmpty() && (normalizedHint.contains(bName) || bName.contains(normalizedHint))) {
                    return b;
                }
            }
        }
        return null;
    }

    private Map<String, Object> toSnapshot(CampusPlace p) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", p.getId());
        map.put("category", p.getCategory() != null ? p.getCategory().name() : null);
        map.put("subCategory", p.getSubCategory());
        map.put("name", p.getName());
        map.put("locationLabel", p.getLocationLabel());
        map.put("roomNumber", p.getRoomNumber());
        Object phone = p.getAttributes() != null ? p.getAttributes().get(CampusPlaceAttributeKeys.PHONE) : null;
        map.put("phone", phone);
        return map;
    }

    private Map<String, Object> mergeValues(String proposedJson, Map<String, Object> overrideValue) {
        Map<String, Object> merged = new LinkedHashMap<>();
        if (proposedJson != null && !proposedJson.isBlank()) {
            try {
                Map<String, Object> parsed = objectMapper.readValue(
                        proposedJson,
                        new TypeReference<Map<String, Object>>() {}
                );
                if (parsed != null) {
                    merged.putAll(parsed);
                }
            } catch (Exception e) {
                throw new IllegalArgumentException("제안 JSON 파싱에 실패했습니다.", e);
            }
        }
        if (overrideValue != null) {
            merged.putAll(overrideValue);
        }
        return merged;
    }

    private String buildEditSummary(DataProposal proposal) {
        String base = "AI 검증 제안 승인 (#" + proposal.getId() + ", 출처: " + proposal.getSourceUrl() + ")";
        return base.length() > 200 ? base.substring(0, 200) : base;
    }

    private static CampusPlaceCategory parseCategoryStrict(Object raw) {
        String s = stringOrNull(raw);
        if (s == null) {
            throw new IllegalArgumentException("카테고리 값이 비어 있습니다.");
        }
        try {
            return CampusPlaceCategory.valueOf(s.toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("유효하지 않은 카테고리입니다: " + s);
        }
    }

    private static CampusType parseCampusStrict(Object raw) {
        String s = stringOrNull(raw);
        if (s == null) {
            throw new IllegalArgumentException("캠퍼스 값이 비어 있습니다.");
        }
        try {
            return CampusType.valueOf(s.toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("유효하지 않은 캠퍼스입니다: " + s);
        }
    }

    private static String defaultSubCategory(CampusPlaceCategory category) {
        return switch (category) {
            case CAFE -> "카페";
            case RESTAURANT -> "식당";
            case CONVENIENCE_STORE -> "편의점";
            case TUMBLER -> "텀블러 세척기";
            default -> "기타";
        };
    }

    private static String requiredStringWithMax(Map<String, Object> map, String key, int maxLen) {
        String val = optionalStringWithMax(map.get(key), key, maxLen);
        if (val == null) {
            throw new IllegalArgumentException("필수 값이 비어 있습니다: " + key);
        }
        return val;
    }

    private static String optionalStringWithMax(Object raw, String key, int maxLen) {
        String val = stringOrNull(raw);
        if (val != null && val.length() > maxLen) {
            throw new IllegalArgumentException(key + " 값은 " + maxLen + "자 이하여야 합니다.");
        }
        return val;
    }

    private static String stringOrNull(Object raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.toString().trim();
        return s.isEmpty() ? null : s;
    }

    private static Double parseCoordinate(Object raw, String field, double min, double max) {
        if (raw == null) {
            return null;
        }
        double val;
        if (raw instanceof Number num) {
            val = num.doubleValue();
        } else {
            String s = raw.toString().trim();
            if (s.isEmpty()) {
                return null;
            }
            try {
                val = Double.parseDouble(s);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException(field + " 좌표 형식이 올바르지 않습니다.");
            }
        }
        if (!Double.isFinite(val) || val < min || val > max) {
            throw new IllegalArgumentException(field + " 좌표가 허용 범위(" + min + "~" + max + ")를 벗어났습니다.");
        }
        return val;
    }
}
