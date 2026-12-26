package kr.inuappcenterportal.inuportal.domain.campusmap.service;

import kr.inuappcenterportal.inuportal.domain.campusmap.enums.CampusPlaceCategory;
import kr.inuappcenterportal.inuportal.domain.campusmap.enums.CampusPlaceStatus;
import kr.inuappcenterportal.inuportal.domain.campusmap.enums.CampusType;
import kr.inuappcenterportal.inuportal.domain.campusmap.model.CampusPlace;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Component
public class CampusPlaceDiffCalculator {

    private static final List<FieldMeta> TOP_LEVEL_FIELDS = List.of(
            new FieldMeta("name", "장소명"),
            new FieldMeta("category", "카테고리"),
            new FieldMeta("campus", "캠퍼스"),
            new FieldMeta("subCategory", "세부 구분"),
            new FieldMeta("locationLabel", "위치"),
            new FieldMeta("roomNumber", "호실"),
            new FieldMeta("latitude", "위도"),
            new FieldMeta("longitude", "경도"),
            new FieldMeta("note", "안내 메모"),
            new FieldMeta("imageUrls", "사진"),
            new FieldMeta("status", "상태")
    );

    private static final Map<String, String> ATTRIBUTE_LABELS = Map.of(
            "departments", "학과",
            "floors", "층별 호실",
            "phone", "대표 전화",
            "officialArtclSeq", "공식 캠퍼스맵 ID",
            "officialDescription", "공식 설명",
            "aedLocations", "자동심장충격기",
            "hasFemaleProducts", "여성용품 비치",
            "bedCount", "침대·빈백",
            "hasChangingRoom", "탈의실",
            "hasShowerRoom", "샤워실"
    );

    public Map<String, Object> toSnapshot(CampusPlace place) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("category", place.getCategory() != null ? place.getCategory().name() : null);
        snapshot.put("campus", place.getCampus() != null ? place.getCampus().name() : null);
        snapshot.put("subCategory", place.getSubCategory());
        snapshot.put("name", place.getName());
        snapshot.put("locationLabel", place.getLocationLabel());
        snapshot.put("roomNumber", place.getRoomNumber());
        snapshot.put("latitude", place.getLatitude());
        snapshot.put("longitude", place.getLongitude());
        snapshot.put("attributes", place.getAttributes() != null
                ? new LinkedHashMap<>(place.getAttributes())
                : new LinkedHashMap<>());
        snapshot.put("note", place.getNote() != null ? place.getNote() : "");
        snapshot.put("imageUrls", place.getImageUrls() != null
                ? new ArrayList<>(place.getImageUrls())
                : new ArrayList<>());
        snapshot.put("status", place.getStatus() != null ? place.getStatus().name() : CampusPlaceStatus.ACTIVE.name());
        return snapshot;
    }

    public List<Map<String, Object>> calculateDiff(Map<String, Object> before, Map<String, Object> after) {
        List<Map<String, Object>> diffs = new ArrayList<>();
        Map<String, Object> safeBefore = before != null ? before : Map.of();
        Map<String, Object> safeAfter = after != null ? after : Map.of();

        for (FieldMeta meta : TOP_LEVEL_FIELDS) {
            Object oldVal = safeBefore.get(meta.key());
            Object newVal = safeAfter.get(meta.key());
            if (!Objects.equals(oldVal, newVal)) {
                diffs.add(buildDiffItem(meta.key(), meta.label(), oldVal, newVal));
            }
        }

        Map<String, Object> beforeAttrs = asMap(safeBefore.get("attributes"));
        Map<String, Object> afterAttrs = asMap(safeAfter.get("attributes"));
        List<String> attrKeys = new ArrayList<>(beforeAttrs.keySet());
        for (String key : afterAttrs.keySet()) {
            if (!attrKeys.contains(key)) {
                attrKeys.add(key);
            }
        }

        for (String attrKey : attrKeys) {
            Object oldVal = beforeAttrs.get(attrKey);
            Object newVal = afterAttrs.get(attrKey);
            if (!Objects.equals(oldVal, newVal)) {
                String label = ATTRIBUTE_LABELS.getOrDefault(attrKey, attrKey);
                diffs.add(buildDiffItem("attributes." + attrKey, label, oldVal, newVal));
            }
        }

        return diffs;
    }

    public CampusPlaceCategory parseCategory(Object value) {
        return value != null ? CampusPlaceCategory.valueOf(String.valueOf(value)) : CampusPlaceCategory.ETC;
    }

    public CampusType parseCampus(Object value) {
        return value != null ? CampusType.valueOf(String.valueOf(value)) : null;
    }

    public CampusPlaceStatus parseStatus(Object value) {
        return value != null ? CampusPlaceStatus.valueOf(String.valueOf(value)) : CampusPlaceStatus.ACTIVE;
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> asMap(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> result = new LinkedHashMap<>();
            map.forEach((k, v) -> result.put(String.valueOf(k), v));
            return result;
        }
        return new LinkedHashMap<>();
    }

    public List<String> asStringList(Object value) {
        if (value instanceof List<?> list) {
            List<String> result = new ArrayList<>();
            for (Object item : list) {
                if (item != null) {
                    result.add(String.valueOf(item));
                }
            }
            return result;
        }
        return new ArrayList<>();
    }

    public Double asDouble(Object value) {
        if (value instanceof Number num) {
            return num.doubleValue();
        }
        return value != null ? Double.parseDouble(String.valueOf(value)) : 0.0;
    }

    public String asNullableString(Object value) {
        return value != null ? String.valueOf(value) : null;
    }

    private Map<String, Object> buildDiffItem(String field, String label, Object before, Object after) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("field", field);
        item.put("label", label);
        item.put("before", before);
        item.put("after", after);
        return item;
    }

    private record FieldMeta(String key, String label) {
    }
}
