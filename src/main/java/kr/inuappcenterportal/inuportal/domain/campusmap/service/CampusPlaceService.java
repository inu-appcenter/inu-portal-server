package kr.inuappcenterportal.inuportal.domain.campusmap.service;

import kr.inuappcenterportal.inuportal.domain.campusmap.dto.req.CampusPlaceArchiveRequest;
import kr.inuappcenterportal.inuportal.domain.campusmap.dto.req.CampusPlaceCreateRequest;
import kr.inuappcenterportal.inuportal.domain.campusmap.dto.req.CampusPlaceReportRequest;
import kr.inuappcenterportal.inuportal.domain.campusmap.dto.req.CampusPlaceRollbackRequest;
import kr.inuappcenterportal.inuportal.domain.campusmap.dto.req.CampusPlaceSeedItem;
import kr.inuappcenterportal.inuportal.domain.campusmap.dto.req.CampusPlaceUpdateRequest;
import kr.inuappcenterportal.inuportal.domain.campusmap.dto.res.CampusPlaceAdminReportResponse;
import kr.inuappcenterportal.inuportal.domain.campusmap.dto.res.CampusPlaceAdminRevisionResponse;
import kr.inuappcenterportal.inuportal.domain.campusmap.dto.res.CampusPlaceDepartmentResponse;
import kr.inuappcenterportal.inuportal.domain.campusmap.dto.res.CampusPlaceResponse;
import kr.inuappcenterportal.inuportal.domain.campusmap.dto.res.CampusPlaceRevisionResponse;
import kr.inuappcenterportal.inuportal.domain.campusmap.enums.CampusPlaceReportStatus;
import kr.inuappcenterportal.inuportal.domain.department.model.SchoolDepartment;
import kr.inuappcenterportal.inuportal.domain.campusmap.enums.CampusPlaceStatus;
import kr.inuappcenterportal.inuportal.domain.campusmap.enums.RevisionActionType;
import kr.inuappcenterportal.inuportal.domain.campusmap.model.CampusPlace;
import kr.inuappcenterportal.inuportal.domain.campusmap.model.CampusPlaceReport;
import kr.inuappcenterportal.inuportal.domain.campusmap.model.CampusPlaceRevision;
import kr.inuappcenterportal.inuportal.domain.campusmap.repository.CampusPlaceReportRepository;
import kr.inuappcenterportal.inuportal.domain.campusmap.repository.CampusPlaceRepository;
import kr.inuappcenterportal.inuportal.domain.campusmap.repository.CampusPlaceRevisionRepository;
import kr.inuappcenterportal.inuportal.domain.image.service.ImageService;
import kr.inuappcenterportal.inuportal.domain.member.model.Member;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyErrorCode;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyException;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class CampusPlaceService {

    private final CampusPlaceRepository placeRepository;
    private final CampusPlaceRevisionRepository revisionRepository;
    private final CampusPlaceReportRepository reportRepository;
    private final CampusPlaceDiffCalculator diffCalculator;
    private final CampusPlaceDepartmentResolver departmentResolver;
    private final ImageService imageService;

    @Value("${campusMapImagePath:/intip-dev/images/campusMap}")
    private String campusMapImagePath;

    @Transactional(readOnly = true)
    public List<CampusPlaceResponse> getActivePlaces() {
        List<SchoolDepartment> activeDepartments = departmentResolver.loadActiveDepartments();
        return placeRepository.findAllByStatusOrderByIdAsc(CampusPlaceStatus.ACTIVE)
                .stream()
                .map(place -> CampusPlaceResponse.from(
                        place,
                        departmentResolver.resolveDepartmentsForPlace(place, activeDepartments)
                ))
                .toList();
    }

    @Transactional(readOnly = true)
    public CampusPlaceResponse getPlace(Long placeId) {
        CampusPlace place = findPlaceOrThrow(placeId);
        return toResponse(place);
    }

    @Transactional(readOnly = true)
    public List<CampusPlaceRevisionResponse> getRevisions(Long placeId, int page, int size) {
        findPlaceOrThrow(placeId);
        int safeSize = Math.min(Math.max(size, 1), 50);
        int safePage = Math.max(page, 0);
        return revisionRepository.findByPlaceIdOrderByVersionDesc(placeId, PageRequest.of(safePage, safeSize))
                .stream()
                .map(CampusPlaceRevisionResponse::from)
                .toList();
    }

    public static final String DEFAULT_SYSTEM_NICKNAME = "인천대 공식 캠퍼스맵";

    @Transactional
    public CampusPlaceResponse createPlace(Member author, CampusPlaceCreateRequest req) {
        return createPlaceInternal(author != null ? author.getId() : null, resolveNickname(author), req);
    }

    @Transactional
    public CampusPlaceResponse createPlaceBySystem(String systemNickname, CampusPlaceCreateRequest req) {
        return createPlaceInternal(null, resolveSystemNickname(systemNickname), req);
    }

    private CampusPlaceResponse createPlaceInternal(Long authorId, String nickname, CampusPlaceCreateRequest req) {
        CampusPlace place = CampusPlace.builder()
                .category(req.getCategory())
                .campus(req.getCampus())
                .subCategory(req.getSubCategory())
                .name(req.getName().trim())
                .locationLabel(req.getLocationLabel().trim())
                .roomNumber(req.getRoomNumber())
                .latitude(req.getLatitude())
                .longitude(req.getLongitude())
                .attributes(departmentResolver.sanitizeAttributes(req.getAttributes()))
                .note(req.getNote())
                .imageUrls(req.getImageUrls())
                .currentVersion(1)
                .status(CampusPlaceStatus.ACTIVE)
                .lastEditorId(authorId)
                .lastEditorNickname(nickname)
                .build();

        CampusPlace saved = placeRepository.save(place);
        Map<String, Object> snapshot = diffCalculator.toSnapshot(saved);

        revisionRepository.save(CampusPlaceRevision.builder()
                .placeId(saved.getId())
                .version(1)
                .actionType(RevisionActionType.CREATE)
                .snapshot(snapshot)
                .diff(List.of())
                .editSummary(req.getEditSummary().trim())
                .authorId(authorId)
                .authorNickname(nickname)
                .build());

        return toResponse(saved);
    }

    @Transactional
    public CampusPlaceResponse updatePlace(Member author, Long placeId, CampusPlaceUpdateRequest req) {
        return updatePlaceInternal(author != null ? author.getId() : null, resolveNickname(author), placeId, req);
    }

    @Transactional
    public CampusPlaceResponse updatePlaceBySystem(String systemNickname, Long placeId, CampusPlaceUpdateRequest req) {
        return updatePlaceInternal(null, resolveSystemNickname(systemNickname), placeId, req);
    }

    private CampusPlaceResponse updatePlaceInternal(Long authorId, String nickname, Long placeId, CampusPlaceUpdateRequest req) {
        CampusPlace place = findPlaceOrThrow(placeId);
        verifyBaseVersion(place, req.getBaseVersion());

        Map<String, Object> beforeSnapshot = diffCalculator.toSnapshot(place);

        place.applyUpdate(
                req.getCategory(),
                req.getCampus(),
                req.getSubCategory(),
                req.getName().trim(),
                req.getLocationLabel().trim(),
                req.getRoomNumber(),
                req.getLatitude(),
                req.getLongitude(),
                departmentResolver.sanitizeAttributes(req.getAttributes()),
                req.getNote(),
                req.getImageUrls(),
                CampusPlaceStatus.ACTIVE,
                authorId,
                nickname
        );

        Map<String, Object> afterSnapshot = diffCalculator.toSnapshot(place);
        List<Map<String, Object>> diff = diffCalculator.calculateDiff(beforeSnapshot, afterSnapshot);

        revisionRepository.save(CampusPlaceRevision.builder()
                .placeId(place.getId())
                .version(place.getCurrentVersion())
                .actionType(RevisionActionType.UPDATE)
                .snapshot(afterSnapshot)
                .diff(diff)
                .editSummary(req.getEditSummary().trim())
                .authorId(authorId)
                .authorNickname(nickname)
                .build());

        return toResponse(place);
    }

    @Transactional
    public CampusPlaceResponse rollbackPlace(Member author, Long placeId, CampusPlaceRollbackRequest req) {
        CampusPlace place = findPlaceOrThrow(placeId);
        verifyBaseVersion(place, req.getBaseVersion());

        if (req.getTargetVersion().equals(place.getCurrentVersion())) {
            throw new MyException(MyErrorCode.CAMPUS_PLACE_INVALID_ROLLBACK);
        }

        CampusPlaceRevision targetRevision = revisionRepository
                .findByPlaceIdAndVersion(placeId, req.getTargetVersion())
                .orElseThrow(() -> new MyException(MyErrorCode.CAMPUS_PLACE_REVISION_NOT_FOUND));

        String nickname = resolveNickname(author);
        Long authorId = author != null ? author.getId() : null;
        Map<String, Object> beforeSnapshot = diffCalculator.toSnapshot(place);
        Map<String, Object> targetSnapshot = targetRevision.getSnapshot();

        place.applyUpdate(
                diffCalculator.parseCategory(targetSnapshot.get("category")),
                diffCalculator.parseCampus(targetSnapshot.get("campus")),
                diffCalculator.asNullableString(targetSnapshot.get("subCategory")),
                String.valueOf(targetSnapshot.get("name")),
                String.valueOf(targetSnapshot.get("locationLabel")),
                diffCalculator.asNullableString(targetSnapshot.get("roomNumber")),
                diffCalculator.asDouble(targetSnapshot.get("latitude")),
                diffCalculator.asDouble(targetSnapshot.get("longitude")),
                diffCalculator.asMap(targetSnapshot.get("attributes")),
                diffCalculator.asNullableString(targetSnapshot.get("note")),
                diffCalculator.asStringList(targetSnapshot.get("imageUrls")),
                diffCalculator.parseStatus(targetSnapshot.get("status")),
                authorId,
                nickname
        );

        Map<String, Object> afterSnapshot = diffCalculator.toSnapshot(place);
        List<Map<String, Object>> diff = diffCalculator.calculateDiff(beforeSnapshot, afterSnapshot);
        String summary = (req.getEditSummary() != null && !req.getEditSummary().isBlank())
                ? req.getEditSummary().trim()
                : "v" + req.getTargetVersion() + " 버전으로 되돌리기";

        revisionRepository.save(CampusPlaceRevision.builder()
                .placeId(place.getId())
                .version(place.getCurrentVersion())
                .actionType(RevisionActionType.ROLLBACK)
                .rolledBackFromVersion(req.getTargetVersion())
                .snapshot(afterSnapshot)
                .diff(diff)
                .editSummary(summary)
                .authorId(authorId)
                .authorNickname(nickname)
                .build());

        return toResponse(place);
    }

    @Transactional
    public CampusPlaceResponse archivePlace(Member author, Long placeId, CampusPlaceArchiveRequest req) {
        CampusPlace place = findPlaceOrThrow(placeId);
        verifyBaseVersion(place, req.getBaseVersion());

        String nickname = resolveNickname(author);
        Long authorId = author != null ? author.getId() : null;
        Map<String, Object> beforeSnapshot = diffCalculator.toSnapshot(place);

        place.archive(authorId, nickname);

        Map<String, Object> afterSnapshot = diffCalculator.toSnapshot(place);
        List<Map<String, Object>> diff = diffCalculator.calculateDiff(beforeSnapshot, afterSnapshot);
        String summary = (req.getEditSummary() != null && !req.getEditSummary().isBlank())
                ? req.getEditSummary().trim()
                : "장소 숨김 처리";

        revisionRepository.save(CampusPlaceRevision.builder()
                .placeId(place.getId())
                .version(place.getCurrentVersion())
                .actionType(RevisionActionType.ARCHIVE)
                .snapshot(afterSnapshot)
                .diff(diff)
                .editSummary(summary)
                .authorId(authorId)
                .authorNickname(nickname)
                .build());

        return toResponse(place);
    }

    public String uploadPlaceImage(Long placeId, MultipartFile image) {
        if (placeId != null && placeId > 0) {
            findPlaceOrThrow(placeId);
        }
        try {
            Path dirPath = Paths.get(campusMapImagePath);
            if (!Files.exists(dirPath)) {
                Files.createDirectories(dirPath);
            }
            long imageSlotId = System.currentTimeMillis();
            imageService.saveImage(imageSlotId, List.of(image), dirPath.toString());
            long targetPlaceId = placeId != null && placeId > 0 ? placeId : 0L;
            return "/api/campus-map/places/" + targetPlaceId + "/images/" + imageSlotId;
        } catch (IOException e) {
            throw new MyException(MyErrorCode.CAMPUS_PLACE_IMAGE_UPLOAD_FAILED);
        }
    }

    public byte[] getPlaceImageBytes(Long imageSlotId) {
        return imageService.getImage(imageSlotId, 1L, campusMapImagePath);
    }

    public MediaType getPlaceImageContentType(Long imageSlotId) {
        return imageService.getImageContentType(imageSlotId, 1L, campusMapImagePath);
    }

    @Transactional
    public Long reportPlace(Member reporter, Long placeId, CampusPlaceReportRequest req) {
        findPlaceOrThrow(placeId);
        CampusPlaceReport report = reportRepository.save(CampusPlaceReport.builder()
                .placeId(placeId)
                .revisionVersion(req.getRevisionVersion())
                .reason(req.getReason().trim())
                .reporterId(reporter != null ? reporter.getId() : null)
                .reporterNickname(resolveNickname(reporter))
                .build());
        return report.getId();
    }

    @Transactional
    public Map<String, Integer> seedPlaces(Member admin, List<CampusPlaceSeedItem> items) {
        int createdCount = 0;
        int skippedCount = 0;
        String nickname = resolveNickname(admin);
        Long adminId = admin != null ? admin.getId() : null;

        for (CampusPlaceSeedItem item : items) {
            if (placeRepository.findByLegacyKey(item.getLegacyKey()).isPresent()) {
                skippedCount++;
                continue;
            }

            CampusPlace place = CampusPlace.builder()
                    .legacyKey(item.getLegacyKey())
                    .category(item.getCategory())
                    .campus(item.getCampus())
                    .subCategory(item.getSubCategory())
                    .name(item.getName().trim())
                    .locationLabel(item.getLocationLabel().trim())
                    .roomNumber(item.getRoomNumber())
                    .latitude(item.getLatitude())
                    .longitude(item.getLongitude())
                    .attributes(departmentResolver.sanitizeAttributes(item.getAttributes()))
                    .note(item.getNote())
                    .imageUrls(item.getImageUrls())
                    .currentVersion(1)
                    .status(CampusPlaceStatus.ACTIVE)
                    .lastEditorId(adminId)
                    .lastEditorNickname(nickname)
                    .build();

            CampusPlace saved = placeRepository.save(place);
            revisionRepository.save(CampusPlaceRevision.builder()
                    .placeId(saved.getId())
                    .version(1)
                    .actionType(RevisionActionType.CREATE)
                    .snapshot(diffCalculator.toSnapshot(saved))
                    .diff(List.of())
                    .editSummary("초기 캠퍼스맵 데이터 이관")
                    .authorId(adminId)
                    .authorNickname(nickname)
                    .build());
            createdCount++;
        }

        Map<String, Integer> result = new LinkedHashMap<>();
        result.put("createdCount", createdCount);
        result.put("skippedCount", skippedCount);
        return result;
    }

    @Transactional(readOnly = true)
    public List<CampusPlaceResponse> getAdminPlaces(String statusFilter) {
        List<CampusPlace> places;
        if ("ACTIVE".equalsIgnoreCase(statusFilter)) {
            places = placeRepository.findAllByStatusOrderByIdAsc(CampusPlaceStatus.ACTIVE);
        } else if ("ARCHIVED".equalsIgnoreCase(statusFilter)) {
            places = placeRepository.findAllByStatusOrderByIdAsc(CampusPlaceStatus.ARCHIVED);
        } else {
            places = placeRepository.findAllByOrderByIdAsc();
        }
        List<SchoolDepartment> activeDepartments = departmentResolver.loadActiveDepartments();
        return places.stream()
                .map(place -> CampusPlaceResponse.from(
                        place,
                        departmentResolver.resolveDepartmentsForPlace(place, activeDepartments)
                ))
                .toList();
    }

    @Transactional
    public CampusPlaceResponse restorePlace(Member admin, Long placeId) {
        CampusPlace place = findPlaceOrThrow(placeId);
        String nickname = resolveNickname(admin);
        Long adminId = admin != null ? admin.getId() : null;
        Map<String, Object> beforeSnapshot = diffCalculator.toSnapshot(place);

        place.restore(adminId, nickname);

        Map<String, Object> afterSnapshot = diffCalculator.toSnapshot(place);
        List<Map<String, Object>> diff = diffCalculator.calculateDiff(beforeSnapshot, afterSnapshot);

        revisionRepository.save(CampusPlaceRevision.builder()
                .placeId(place.getId())
                .version(place.getCurrentVersion())
                .actionType(RevisionActionType.RESTORE)
                .snapshot(afterSnapshot)
                .diff(diff)
                .editSummary("관리자 장소 복구")
                .authorId(adminId)
                .authorNickname(nickname)
                .build());

        return toResponse(place);
    }

    @Transactional(readOnly = true)
    public List<CampusPlaceAdminReportResponse> getAdminReports(String statusFilter) {
        List<CampusPlaceReport> reports;
        if (statusFilter != null && !"ALL".equalsIgnoreCase(statusFilter)) {
            CampusPlaceReportStatus status = CampusPlaceReportStatus.valueOf(statusFilter.toUpperCase());
            reports = reportRepository.findAllByStatusOrderByIdDesc(status);
        } else {
            reports = reportRepository.findAllByOrderByIdDesc();
        }
        Map<Long, CampusPlace> placeMap = loadPlaceMapByIds(
                reports.stream().map(CampusPlaceReport::getPlaceId).distinct().toList()
        );
        return reports.stream()
                .map(report -> CampusPlaceAdminReportResponse.of(report, placeMap.get(report.getPlaceId())))
                .toList();
    }

    @Transactional
    public CampusPlaceAdminReportResponse handleReport(Member admin, Long reportId, CampusPlaceReportStatus status) {
        CampusPlaceReport report = reportRepository.findById(reportId)
                .orElseThrow(() -> new MyException(MyErrorCode.CAMPUS_PLACE_REPORT_NOT_FOUND));
        report.handle(status, admin != null ? admin.getId() : null, resolveNickname(admin));
        CampusPlace place = placeRepository.findById(report.getPlaceId()).orElse(null);
        return CampusPlaceAdminReportResponse.of(report, place);
    }

    @Transactional(readOnly = true)
    public List<CampusPlaceAdminRevisionResponse> getAdminRecentRevisions(int page, int size) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        int safePage = Math.max(page, 0);
        List<CampusPlaceRevision> revisions = revisionRepository.findAllByOrderByIdDesc(
                PageRequest.of(safePage, safeSize)
        );
        Map<Long, CampusPlace> placeMap = loadPlaceMapByIds(
                revisions.stream().map(CampusPlaceRevision::getPlaceId).distinct().toList()
        );
        return revisions.stream()
                .map(revision -> CampusPlaceAdminRevisionResponse.of(revision, placeMap.get(revision.getPlaceId())))
                .toList();
    }

    private Map<Long, CampusPlace> loadPlaceMapByIds(List<Long> placeIds) {
        if (placeIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, CampusPlace> map = new LinkedHashMap<>();
        for (CampusPlace place : placeRepository.findAllById(placeIds)) {
            map.put(place.getId(), place);
        }
        return map;
    }

    private CampusPlace findPlaceOrThrow(Long placeId) {
        return placeRepository.findById(placeId)
                .orElseThrow(() -> new MyException(MyErrorCode.CAMPUS_PLACE_NOT_FOUND));
    }

    private void verifyBaseVersion(CampusPlace place, Integer baseVersion) {
        if (!place.getCurrentVersion().equals(baseVersion)) {
            throw new MyException(MyErrorCode.CAMPUS_PLACE_VERSION_CONFLICT);
        }
    }

    private CampusPlaceResponse toResponse(CampusPlace place) {
        List<SchoolDepartment> activeDepartments = departmentResolver.loadActiveDepartments();
        List<CampusPlaceDepartmentResponse> resolved = departmentResolver.resolveDepartmentsForPlace(place, activeDepartments);
        return CampusPlaceResponse.from(place, resolved);
    }

    private String resolveNickname(Member member) {
        if (member == null || member.getNickname() == null || member.getNickname().isBlank()) {
            return "학우";
        }
        return member.getNickname();
    }

    private String resolveSystemNickname(String systemNickname) {
        if (systemNickname == null || systemNickname.isBlank()) {
            return DEFAULT_SYSTEM_NICKNAME;
        }
        return systemNickname.trim();
    }
}
