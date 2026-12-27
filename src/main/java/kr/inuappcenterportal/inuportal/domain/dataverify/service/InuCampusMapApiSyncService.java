package kr.inuappcenterportal.inuportal.domain.dataverify.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import kr.inuappcenterportal.inuportal.domain.campusmap.dto.req.CampusPlaceCreateRequest;
import kr.inuappcenterportal.inuportal.domain.campusmap.dto.req.CampusPlaceUpdateRequest;
import kr.inuappcenterportal.inuportal.domain.campusmap.enums.CampusPlaceCategory;
import kr.inuappcenterportal.inuportal.domain.campusmap.enums.CampusPlaceStatus;
import kr.inuappcenterportal.inuportal.domain.campusmap.enums.CampusType;
import kr.inuappcenterportal.inuportal.domain.campusmap.model.CampusPlace;
import kr.inuappcenterportal.inuportal.domain.campusmap.model.CampusPlaceAttributeKeys;
import kr.inuappcenterportal.inuportal.domain.campusmap.repository.CampusPlaceRepository;
import kr.inuappcenterportal.inuportal.domain.campusmap.service.CampusPlaceService;
import kr.inuappcenterportal.inuportal.domain.dataverify.client.InuCampusMapApiClient;
import kr.inuappcenterportal.inuportal.domain.dataverify.client.InuCampusMapApiClient.OfficialPlaceDetail;
import kr.inuappcenterportal.inuportal.domain.dataverify.client.InuCampusMapApiClient.OfficialPlaceSummary;
import kr.inuappcenterportal.inuportal.domain.dataverify.dto.OfficialCampusMapSyncResultDto;
import kr.inuappcenterportal.inuportal.domain.dataverify.enums.DataProposalAction;
import kr.inuappcenterportal.inuportal.domain.dataverify.enums.DataProposalConfidence;
import kr.inuappcenterportal.inuportal.domain.dataverify.enums.DataProposalStatus;
import kr.inuappcenterportal.inuportal.domain.dataverify.handler.CampusMapVerifyHandler;
import kr.inuappcenterportal.inuportal.domain.dataverify.model.DataProposal;
import kr.inuappcenterportal.inuportal.domain.dataverify.repository.DataProposalRepository;
import kr.inuappcenterportal.inuportal.domain.member.model.Member;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 인천대학교 공식 캠퍼스맵(739) JSON API 데이터를 CampusPlace(BUILDING)로 동기화한다.
 * - 필드 소유권 분리: 좌표, floors, phone, officialDescription, officialArtclSeq, imageUrls만 갱신하고
 *   departments, note, 비건물 카테고리는 건드리지 않는다.
 * - 자동 삭제 금지: 공식 목록에 없는 기존 건물은 삭제하지 않고 로그만 남긴다.
 * - 자체 업로드 사진 보호: 비-inu.ac.kr 이미지가 있는 건물은 덮어쓰지 않고 DataProposal로 제안한다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class InuCampusMapApiSyncService {

    public static final String SYSTEM_NICKNAME = "인천대 공식 캠퍼스맵";
    private static final String SCHEDULED_SUMMARY = "공식 캠퍼스맵(739) 정기 자동 동기화";
    private static final String MANUAL_SUMMARY_PREFIX = "공식 캠퍼스맵(739) 관리자 수동 동기화";
    private static final double COORD_EPSILON = 0.00001;
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private static final List<CampusSource> CAMPUS_SOURCES = List.of(
            new CampusSource("8", CampusType.SONGDO, "송도캠퍼스"),
            new CampusSource("10", CampusType.MICHUHOL, "미추홀캠퍼스"),
            new CampusSource("9", CampusType.JEMULPO, "제물포캠퍼스")
    );

    private static final List<String> NON_BUILDING_KEYWORDS = List.of(
            "자동심장충격기"
    );

    private static final Pattern NUMBERED_BUILDING_PATTERN = Pattern.compile("^0*(\\d+(?:-\\d+)?)\\.\\s*(.+)$");
    private static final Pattern LOCATION_NO_PATTERN = Pattern.compile("^0*(\\d+(?:-\\d+)?)호관");
    private static final Pattern AED_CAMPUS_PREFIX_PATTERN = Pattern.compile("^(송도캠퍼스|미추홀캠퍼스|제물포캠퍼스)\\s*");

    private final InuCampusMapApiClient apiClient;
    private final CampusPlaceRepository placeRepository;
    private final CampusPlaceService campusPlaceService;
    private final DataProposalRepository proposalRepository;
    private final ObjectMapper objectMapper;
    private final AtomicBoolean syncRunning = new AtomicBoolean(false);

    public OfficialCampusMapSyncResultDto syncOfficialCampusMap(Member triggerAdmin) {
        if (!syncRunning.compareAndSet(false, true)) {
            throw new IllegalStateException("공식 캠퍼스맵 동기화가 이미 실행 중입니다.");
        }
        try {
            return runSync(triggerAdmin);
        } finally {
            syncRunning.set(false);
        }
    }

    private OfficialCampusMapSyncResultDto runSync(Member triggerAdmin) {
        String editSummary = buildEditSummary(triggerAdmin);
        List<CampusPlace> existingBuildings = placeRepository.findAllByStatusOrderByIdAsc(CampusPlaceStatus.ACTIVE)
                .stream()
                .filter(p -> p.getCategory() == CampusPlaceCategory.BUILDING)
                .toList();

        Set<Long> matchedIds = new LinkedHashSet<>();
        Set<String> seenArtclSeqs = new LinkedHashSet<>();
        Map<CampusType, Map<String, List<String>>> aedByCampus = new LinkedHashMap<>();
        int fetchedCount = 0;
        int createdCount = 0;
        int updatedCount = 0;
        int unchangedCount = 0;
        int imageProposalCount = 0;
        int skippedNonBuildingCount = 0;
        int failedCount = 0;

        for (CampusSource source : CAMPUS_SOURCES) {
            List<OfficialPlaceSummary> summaries;
            try {
                summaries = apiClient.fetchPlaceList(source.ctgrSeq());
            } catch (Exception e) {
                failedCount++;
                log.warn("official_campus_map_list_failed ctgrSeq={} error={}", source.ctgrSeq(), e.getMessage());
                continue;
            }

            for (OfficialPlaceSummary summary : summaries) {
                fetchedCount++;
                String artclNm = summary.getArtclNm() != null ? summary.getArtclNm().trim() : "";
                String artclSeq = summary.getArtclSeq() != null ? summary.getArtclSeq().trim() : "";
                if (isNonBuilding(artclNm)) {
                    skippedNonBuildingCount++;
                    if (isAedItem(artclNm) && !artclSeq.isEmpty()) {
                        collectAedLocations(source, artclSeq, aedByCampus);
                    }
                    continue;
                }

                if (artclSeq.isEmpty()) {
                    failedCount++;
                    log.warn("official_campus_map_missing_seq ctgrSeq={} artclNm={}", source.ctgrSeq(), artclNm);
                    continue;
                }
                if (!seenArtclSeqs.add(artclSeq)) {
                    log.warn("official_campus_map_duplicate_seq_skipped artclSeq={} artclNm={}", artclSeq, artclNm);
                    continue;
                }

                try {
                    OfficialPlaceDetail detail = apiClient.fetchPlaceDetail(artclSeq);
                    CampusPlace matched = findMatchingBuilding(existingBuildings, source.campus(), artclSeq, artclNm);
                    if (matched == null) {
                        boolean created = createBuilding(source, summary, detail, editSummary);
                        if (created) {
                            createdCount++;
                        } else {
                            failedCount++;
                        }
                        continue;
                    }

                    matchedIds.add(matched.getId());
                    UpdateOutcome outcome = updateBuilding(matched, source, summary, detail, editSummary);
                    if (outcome.updated()) {
                        updatedCount++;
                    } else {
                        unchangedCount++;
                    }
                    if (outcome.imageProposalCreated()) {
                        imageProposalCount++;
                    }
                } catch (Exception e) {
                    failedCount++;
                    log.warn("official_campus_map_sync_item_failed artclSeq={} artclNm={} error={}",
                            artclSeq, artclNm, e.getMessage());
                }
            }
        }

        for (CampusPlace building : existingBuildings) {
            if (!matchedIds.contains(building.getId())) {
                log.warn("official_campus_map_unmatched_existing_building id={} campus={} location={} name={}",
                        building.getId(), building.getCampus(), building.getLocationLabel(), building.getName());
            }
        }

        if (!aedByCampus.isEmpty()) {
            int aedUpdated = applyAedLocations(aedByCampus, editSummary);
            log.info("official_campus_map_aed_applied updatedBuildings={}", aedUpdated);
        }

        OfficialCampusMapSyncResultDto result = OfficialCampusMapSyncResultDto.builder()
                .fetchedCount(fetchedCount)
                .createdCount(createdCount)
                .updatedCount(updatedCount)
                .unchangedCount(unchangedCount)
                .imageProposalCount(imageProposalCount)
                .skippedNonBuildingCount(skippedNonBuildingCount)
                .failedCount(failedCount)
                .executedAt(LocalDateTime.now(KST))
                .build();

        log.info("official_campus_map_sync_done fetched={} created={} updated={} unchanged={} imageProposals={} skipped={} failed={}",
                fetchedCount, createdCount, updatedCount, unchangedCount, imageProposalCount, skippedNonBuildingCount, failedCount);
        return result;
    }

    private boolean createBuilding(
            CampusSource source,
            OfficialPlaceSummary summary,
            OfficialPlaceDetail detail,
            String editSummary
    ) {
        Double lat = parseDouble(summary.getLatitude());
        Double lng = parseDouble(summary.getLongitude());
        if (lat == null || lng == null) {
            log.warn("official_campus_map_missing_coords_for_create artclSeq={} artclNm={}",
                    summary.getArtclSeq(), summary.getArtclNm());
            return false;
        }

        String rawName = firstNonBlank(detail != null ? detail.getArtclNm() : null, summary.getArtclNm());
        ParsedBuildingName parsed = parseBuildingName(rawName, source.koreanLabel());

        Map<String, Object> attrs = new LinkedHashMap<>();
        attrs.put(CampusPlaceAttributeKeys.OFFICIAL_ARTCL_SEQ, summary.getArtclSeq().trim());
        String phone = normalizeNullableString(detail != null ? detail.getTelno() : null);
        if (phone != null) {
            attrs.put(CampusPlaceAttributeKeys.PHONE, phone);
        }
        String description = InuCampusMapApiClient.stripHtmlText(detail != null ? detail.getArtclCn() : null);
        if (description != null) {
            attrs.put(CampusPlaceAttributeKeys.OFFICIAL_DESCRIPTION, description);
        }
        List<Map<String, Object>> floors = InuCampusMapApiClient.parseFacilityFloors(detail != null ? detail.getFacilityCn() : null);
        if (!floors.isEmpty()) {
            attrs.put(CampusPlaceAttributeKeys.FLOORS, floors);
        }

        String imageUrl = InuCampusMapApiClient.normalizeImageUrl(detail != null ? detail.getImgPath() : null);
        List<String> imageUrls = imageUrl != null ? List.of(imageUrl) : List.of();

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("category", CampusPlaceCategory.BUILDING.name());
        payload.put("campus", source.campus().name());
        payload.put("subCategory", source.koreanLabel());
        payload.put("name", truncate(parsed.name(), 100));
        payload.put("locationLabel", truncate(parsed.locationLabel(), 100));
        payload.put("roomNumber", null);
        payload.put("latitude", lat);
        payload.put("longitude", lng);
        payload.put("attributes", attrs);
        payload.put("note", "");
        payload.put("imageUrls", imageUrls);
        payload.put("editSummary", editSummary);

        CampusPlaceCreateRequest req = objectMapper.convertValue(payload, CampusPlaceCreateRequest.class);
        campusPlaceService.createPlaceBySystem(SYSTEM_NICKNAME, req);
        return true;
    }

    private UpdateOutcome updateBuilding(
            CampusPlace place,
            CampusSource source,
            OfficialPlaceSummary summary,
            OfficialPlaceDetail detail,
            String editSummary
    ) {
        boolean changed = false;
        boolean imageProposalCreated = false;

        Double nextLat = place.getLatitude();
        Double apiLat = parseDouble(summary.getLatitude());
        if (apiLat != null && (nextLat == null || Math.abs(nextLat - apiLat) >= COORD_EPSILON)) {
            nextLat = apiLat;
            changed = true;
        }

        Double nextLng = place.getLongitude();
        Double apiLng = parseDouble(summary.getLongitude());
        if (apiLng != null && (nextLng == null || Math.abs(nextLng - apiLng) >= COORD_EPSILON)) {
            nextLng = apiLng;
            changed = true;
        }

        Map<String, Object> nextAttrs = place.getAttributes() != null
                ? new LinkedHashMap<>(place.getAttributes())
                : new LinkedHashMap<>();

        String artclSeq = summary.getArtclSeq().trim();
        if (!Objects.equals(nextAttrs.get(CampusPlaceAttributeKeys.OFFICIAL_ARTCL_SEQ), artclSeq)) {
            nextAttrs.put(CampusPlaceAttributeKeys.OFFICIAL_ARTCL_SEQ, artclSeq);
            changed = true;
        }

        if (detail != null) {
            String phone = normalizeNullableString(detail.getTelno());
            if (phone != null && !Objects.equals(nextAttrs.get(CampusPlaceAttributeKeys.PHONE), phone)) {
                nextAttrs.put(CampusPlaceAttributeKeys.PHONE, phone);
                changed = true;
            }

            String description = InuCampusMapApiClient.stripHtmlText(detail.getArtclCn());
            if (description != null && !Objects.equals(nextAttrs.get(CampusPlaceAttributeKeys.OFFICIAL_DESCRIPTION), description)) {
                nextAttrs.put(CampusPlaceAttributeKeys.OFFICIAL_DESCRIPTION, description);
                changed = true;
            }

            List<Map<String, Object>> floors = InuCampusMapApiClient.parseFacilityFloors(detail.getFacilityCn());
            if (!floors.isEmpty() && !Objects.equals(nextAttrs.get(CampusPlaceAttributeKeys.FLOORS), floors)) {
                nextAttrs.put(CampusPlaceAttributeKeys.FLOORS, floors);
                changed = true;
            }
        }

        List<String> nextImageUrls = place.getImageUrls() != null ? place.getImageUrls() : List.of();
        String officialImageUrl = InuCampusMapApiClient.normalizeImageUrl(detail != null ? detail.getImgPath() : null);
        if (officialImageUrl != null) {
            List<String> desiredImages = List.of(officialImageUrl);
            if (!Objects.equals(nextImageUrls, desiredImages)) {
                if (canAutoReplaceImages(nextImageUrls)) {
                    nextImageUrls = desiredImages;
                    changed = true;
                } else {
                    imageProposalCreated = enqueueImageProposal(place, nextImageUrls, officialImageUrl, source);
                }
            }
        }

        if (!changed) {
            return new UpdateOutcome(false, imageProposalCreated);
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("baseVersion", place.getCurrentVersion());
        payload.put("category", place.getCategory().name());
        payload.put("campus", place.getCampus() != null ? place.getCampus().name() : source.campus().name());
        payload.put("subCategory", place.getSubCategory());
        payload.put("name", place.getName());
        payload.put("locationLabel", place.getLocationLabel());
        payload.put("roomNumber", place.getRoomNumber());
        payload.put("latitude", nextLat);
        payload.put("longitude", nextLng);
        payload.put("attributes", nextAttrs);
        payload.put("note", place.getNote());
        payload.put("imageUrls", nextImageUrls);
        payload.put("editSummary", editSummary);

        CampusPlaceUpdateRequest req = objectMapper.convertValue(payload, CampusPlaceUpdateRequest.class);
        campusPlaceService.updatePlaceBySystem(SYSTEM_NICKNAME, place.getId(), req);
        return new UpdateOutcome(true, imageProposalCreated);
    }

    private boolean enqueueImageProposal(
            CampusPlace place,
            List<String> currentImages,
            String officialImageUrl,
            CampusSource source
    ) {
        String dedupKey = sha256Hex("official-739-image:" + place.getId() + ":" + officialImageUrl);
        if (proposalRepository.existsByDedupKey(dedupKey)) {
            return false;
        }
        String contentHash = sha256Hex(officialImageUrl);
        Map<String, Object> previous = new LinkedHashMap<>();
        previous.put("name", place.getName());
        previous.put("locationLabel", place.getLocationLabel());
        previous.put("imageUrls", currentImages);

        Map<String, Object> proposed = new LinkedHashMap<>();
        proposed.put("imageUrls", List.of(officialImageUrl));

        DataProposal proposal = DataProposal.builder()
                .jobId("official-739-" + LocalDateTime.now(KST).toLocalDate())
                .dedupKey(dedupKey)
                .domain(CampusMapVerifyHandler.DOMAIN)
                .actionType(DataProposalAction.UPDATE)
                .targetEntityId(place.getId())
                .previousValueJson(toJson(previous))
                .proposedValueJson(toJson(proposed))
                .sourceUrl(InuCampusMapApiClient.REFERER_URL)
                .crawledAt(LocalDateTime.now(KST).toString())
                .contentHash(contentHash)
                .evidenceQuote(source.koreanLabel() + " 공식 캠퍼스맵(739) 대표 사진 URL: " + officialImageUrl)
                .quoteVerified(true)
                .reason("기존 자체 업로드 사진이 등록되어 있어 덮어쓰지 않고 공식 캠퍼스맵 사진으로 교체 제안합니다.")
                .confidence(DataProposalConfidence.HIGH)
                .status(DataProposalStatus.PENDING)
                .build();
        proposalRepository.save(proposal);
        return true;
    }

    CampusPlace findMatchingBuilding(
            List<CampusPlace> buildings,
            CampusType campus,
            String artclSeq,
            String artclNm
    ) {
        for (CampusPlace place : buildings) {
            if (place.getAttributes() == null) {
                continue;
            }
            Object storedSeq = place.getAttributes().get(CampusPlaceAttributeKeys.OFFICIAL_ARTCL_SEQ);
            if (storedSeq != null && artclSeq.equals(String.valueOf(storedSeq).trim())) {
                return place;
            }
        }

        Matcher numMatcher = NUMBERED_BUILDING_PATTERN.matcher(artclNm.trim());
        String apiBuildingNo = numMatcher.matches() ? numMatcher.group(1) : null;
        if (apiBuildingNo != null) {
            for (CampusPlace place : buildings) {
                if (place.getCampus() != campus) {
                    continue;
                }
                String loc = place.getLocationLabel() != null ? place.getLocationLabel().replace(" ", "") : "";
                Matcher locMatcher = LOCATION_NO_PATTERN.matcher(loc);
                if (locMatcher.find() && apiBuildingNo.equals(locMatcher.group(1))) {
                    return place;
                }
            }
        }

        String normalizedApiName = normalizeBuildingName(artclNm);
        if (normalizedApiName.length() >= 2) {
            for (CampusPlace place : buildings) {
                if (place.getCampus() != campus) {
                    continue;
                }
                String normalizedPlaceName = normalizeBuildingName(place.getName());
                if (!normalizedPlaceName.isEmpty() && normalizedPlaceName.equals(normalizedApiName)) {
                    return place;
                }
                String normalizedLocation = normalizeBuildingName(place.getLocationLabel());
                if (!normalizedLocation.isEmpty() && normalizedLocation.equals(normalizedApiName)) {
                    return place;
                }
            }
        }
        return null;
    }

    static boolean canAutoReplaceImages(List<String> currentImages) {
        if (currentImages == null || currentImages.isEmpty()) {
            return true;
        }
        for (String url : currentImages) {
            if (!isOfficialInuUrl(url)) {
                return false;
            }
        }
        return true;
    }

    private static boolean isOfficialInuUrl(String url) {
        if (url == null || url.isBlank()) {
            return false;
        }
        try {
            URI uri = URI.create(url.trim());
            String host = uri.getHost();
            return host != null && (host.equalsIgnoreCase("inu.ac.kr") || host.toLowerCase().endsWith(".inu.ac.kr"));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static boolean isAedItem(String artclNm) {
        return artclNm != null && artclNm.contains("자동심장충격기");
    }

    private void collectAedLocations(
            CampusSource source,
            String artclSeq,
            Map<CampusType, Map<String, List<String>>> aedByCampus
    ) {
        try {
            OfficialPlaceDetail detail = apiClient.fetchPlaceDetail(artclSeq);
            if (detail == null) {
                return;
            }
            String html = detail.getFacilityCn() != null && !detail.getFacilityCn().isBlank()
                    ? detail.getFacilityCn()
                    : detail.getArtclCn();
            Map<String, List<String>> parsed = InuCampusMapApiClient.parseAedLocationsByBuilding(html);
            if (!parsed.isEmpty()) {
                Map<String, List<String>> campusMap = aedByCampus.computeIfAbsent(source.campus(), k -> new LinkedHashMap<>());
                parsed.forEach((buildingLabel, locs) -> {
                    List<String> target = campusMap.computeIfAbsent(buildingLabel, k -> new java.util.ArrayList<>());
                    for (String loc : locs) {
                        if (!target.contains(loc)) {
                            target.add(loc);
                        }
                    }
                });
            }
        } catch (Exception e) {
            log.warn("official_campus_map_aed_fetch_failed ctgrSeq={} artclSeq={} error={}",
                    source.ctgrSeq(), artclSeq, e.getMessage());
        }
    }

    private int applyAedLocations(
            Map<CampusType, Map<String, List<String>>> aedByCampus,
            String editSummary
    ) {
        List<CampusPlace> activeBuildings = placeRepository.findAllByStatusOrderByIdAsc(CampusPlaceStatus.ACTIVE)
                .stream()
                .filter(p -> p.getCategory() == CampusPlaceCategory.BUILDING)
                .toList();

        Map<Long, List<String>> pendingByPlaceId = new LinkedHashMap<>();
        Map<Long, CampusPlace> placeById = new LinkedHashMap<>();
        for (CampusPlace b : activeBuildings) {
            placeById.put(b.getId(), b);
        }

        for (Map.Entry<CampusType, Map<String, List<String>>> campusEntry : aedByCampus.entrySet()) {
            CampusType campus = campusEntry.getKey();
            for (Map.Entry<String, List<String>> item : campusEntry.getValue().entrySet()) {
                List<CampusPlace> matchedList = findMatchingBuildingsForAed(activeBuildings, campus, item.getKey());
                if (matchedList.isEmpty()) {
                    log.warn("official_campus_map_aed_unmatched campus={} label={}", campus, item.getKey());
                    continue;
                }
                for (CampusPlace matched : matchedList) {
                    List<String> merged = pendingByPlaceId.computeIfAbsent(matched.getId(), k -> new java.util.ArrayList<>());
                    for (String loc : item.getValue()) {
                        if (!merged.contains(loc)) {
                            merged.add(loc);
                        }
                    }
                }
            }
        }

        int updated = 0;
        for (Map.Entry<Long, List<String>> entry : pendingByPlaceId.entrySet()) {
            CampusPlace place = placeById.get(entry.getKey());
            if (place == null) {
                continue;
            }
            Map<String, Object> nextAttrs = place.getAttributes() != null
                    ? new LinkedHashMap<>(place.getAttributes())
                    : new LinkedHashMap<>();
            List<String> nextLocations = entry.getValue();
            if (Objects.equals(nextAttrs.get(CampusPlaceAttributeKeys.AED_LOCATIONS), nextLocations)) {
                continue;
            }
            nextAttrs.put(CampusPlaceAttributeKeys.AED_LOCATIONS, nextLocations);

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("baseVersion", place.getCurrentVersion());
            payload.put("category", place.getCategory().name());
            payload.put("campus", place.getCampus() != null ? place.getCampus().name() : null);
            payload.put("subCategory", place.getSubCategory());
            payload.put("name", place.getName());
            payload.put("locationLabel", place.getLocationLabel());
            payload.put("roomNumber", place.getRoomNumber());
            payload.put("latitude", place.getLatitude());
            payload.put("longitude", place.getLongitude());
            payload.put("attributes", nextAttrs);
            payload.put("note", place.getNote());
            payload.put("imageUrls", place.getImageUrls() != null ? place.getImageUrls() : List.of());
            payload.put("editSummary", editSummary);

            try {
                CampusPlaceUpdateRequest req = objectMapper.convertValue(payload, CampusPlaceUpdateRequest.class);
                campusPlaceService.updatePlaceBySystem(SYSTEM_NICKNAME, place.getId(), req);
                updated++;
            } catch (Exception e) {
                log.warn("official_campus_map_aed_update_failed placeId={} error={}", place.getId(), e.getMessage());
            }
        }
        return updated;
    }

    List<CampusPlace> findMatchingBuildingsForAed(
            List<CampusPlace> buildings,
            CampusType campus,
            String rawAedLabel
    ) {
        if (rawAedLabel == null || rawAedLabel.isBlank()) {
            return List.of();
        }
        String withoutCampusPrefix = AED_CAMPUS_PREFIX_PATTERN.matcher(rawAedLabel.trim()).replaceFirst("");
        Matcher noMatcher = LOCATION_NO_PATTERN.matcher(withoutCampusPrefix.replace(" ", ""));
        if (noMatcher.find()) {
            String buildingNo = noMatcher.group(1);
            for (CampusPlace place : buildings) {
                if (place.getCampus() != campus) {
                    continue;
                }
                String loc = place.getLocationLabel() != null ? place.getLocationLabel().replace(" ", "") : "";
                Matcher locMatcher = LOCATION_NO_PATTERN.matcher(loc);
                if (locMatcher.find() && buildingNo.equals(locMatcher.group(1))) {
                    return List.of(place);
                }
            }
        }

        String normalizedTarget = normalizeBuildingName(withoutCampusPrefix);
        if (normalizedTarget.length() < 2) {
            return List.of();
        }

        for (CampusPlace place : buildings) {
            if (place.getCampus() != campus) {
                continue;
            }
            if (normalizedTarget.equals(normalizeBuildingName(place.getName()))
                    || normalizedTarget.equals(normalizeBuildingName(place.getLocationLabel()))) {
                return List.of(place);
            }
        }

        List<CampusPlace> prefixMatches = new java.util.ArrayList<>();
        for (CampusPlace place : buildings) {
            if (place.getCampus() != campus) {
                continue;
            }
            String normLoc = normalizeBuildingName(place.getLocationLabel());
            String normName = normalizeBuildingName(place.getName());
            if ((!normLoc.isEmpty() && normLoc.startsWith(normalizedTarget))
                    || (!normName.isEmpty() && normName.startsWith(normalizedTarget))) {
                prefixMatches.add(place);
            }
        }
        return prefixMatches;
    }

    private static boolean isNonBuilding(String artclNm) {
        if (artclNm == null || artclNm.isBlank()) {
            return true;
        }
        for (String keyword : NON_BUILDING_KEYWORDS) {
            if (artclNm.contains(keyword)) {
                return true;
            }
        }
        return false;
    }

    static ParsedBuildingName parseBuildingName(String rawName, String fallbackLocation) {
        String trimmed = rawName != null ? rawName.trim() : "";
        Matcher matcher = NUMBERED_BUILDING_PATTERN.matcher(trimmed);
        if (matcher.matches()) {
            String locationLabel = matcher.group(1) + "호관";
            String name = matcher.group(2).trim();
            return new ParsedBuildingName(locationLabel, name.isEmpty() ? trimmed : name);
        }
        return new ParsedBuildingName(fallbackLocation, trimmed);
    }

    private static String normalizeBuildingName(String raw) {
        if (raw == null) {
            return "";
        }
        String withoutPrefix = raw.trim().replaceFirst("^0*\\d+(?:-\\d+)?\\.\\s*", "");
        return withoutPrefix.replaceAll("[\\s·.,()\\-_]+", "").toLowerCase();
    }

    private String buildEditSummary(Member triggerAdmin) {
        if (triggerAdmin == null) {
            return SCHEDULED_SUMMARY;
        }
        String nickname = triggerAdmin.getNickname();
        if (nickname == null || nickname.isBlank()) {
            return MANUAL_SUMMARY_PREFIX;
        }
        return truncate(MANUAL_SUMMARY_PREFIX + " (" + nickname.trim() + ")", 200);
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("제안 JSON 직렬화 실패: " + e.getMessage(), e);
        }
    }

    private static String sha256Hex(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 알고리즘을 사용할 수 없습니다.", e);
        }
    }

    private static Double parseDouble(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            double parsed = Double.parseDouble(raw.trim());
            return Double.isFinite(parsed) ? parsed : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String normalizeNullableString(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String firstNonBlank(String primary, String fallback) {
        if (primary != null && !primary.isBlank()) {
            return primary.trim();
        }
        return fallback != null ? fallback.trim() : "";
    }

    private static String truncate(String value, int maxLen) {
        if (value == null) {
            return "";
        }
        return value.length() <= maxLen ? value : value.substring(0, maxLen);
    }

    private record CampusSource(String ctgrSeq, CampusType campus, String koreanLabel) {
    }

    record ParsedBuildingName(String locationLabel, String name) {
    }

    private record UpdateOutcome(boolean updated, boolean imageProposalCreated) {
    }
}
