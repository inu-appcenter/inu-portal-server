package kr.inuappcenterportal.inuportal.domain.campusmap.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import kr.inuappcenterportal.inuportal.domain.campusmap.dto.req.CampusPlaceArchiveRequest;
import kr.inuappcenterportal.inuportal.domain.campusmap.dto.req.CampusPlaceCreateRequest;
import kr.inuappcenterportal.inuportal.domain.campusmap.dto.req.CampusPlaceReportHandleRequest;
import kr.inuappcenterportal.inuportal.domain.campusmap.dto.req.CampusPlaceReportRequest;
import kr.inuappcenterportal.inuportal.domain.campusmap.dto.req.CampusPlaceRollbackRequest;
import kr.inuappcenterportal.inuportal.domain.campusmap.dto.req.CampusPlaceSeedItem;
import kr.inuappcenterportal.inuportal.domain.campusmap.dto.req.CampusPlaceUpdateRequest;
import kr.inuappcenterportal.inuportal.domain.campusmap.dto.res.CampusPlaceAdminReportResponse;
import kr.inuappcenterportal.inuportal.domain.campusmap.dto.res.CampusPlaceAdminRevisionResponse;
import kr.inuappcenterportal.inuportal.domain.campusmap.dto.res.CampusPlaceResponse;
import kr.inuappcenterportal.inuportal.domain.campusmap.dto.res.CampusPlaceRevisionResponse;
import kr.inuappcenterportal.inuportal.domain.campusmap.service.CampusPlaceService;
import kr.inuappcenterportal.inuportal.domain.member.model.Member;
import kr.inuappcenterportal.inuportal.global.dto.ResponseDto;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/campus-map")
@Tag(name = "CampusMap", description = "캠퍼스맵 위키 API")
public class CampusMapController {

    private final CampusPlaceService campusPlaceService;

    @Operation(summary = "활성 장소 목록 조회")
    @GetMapping("/places")
    public ResponseEntity<ResponseDto<List<CampusPlaceResponse>>> getPlaces() {
        return ResponseEntity.ok(ResponseDto.of(campusPlaceService.getActivePlaces(), "캠퍼스맵 장소 목록 조회 성공"));
    }

    @Operation(summary = "장소 단건 조회")
    @GetMapping("/places/{placeId}")
    public ResponseEntity<ResponseDto<CampusPlaceResponse>> getPlace(@PathVariable Long placeId) {
        return ResponseEntity.ok(ResponseDto.of(campusPlaceService.getPlace(placeId), "캠퍼스맵 장소 조회 성공"));
    }

    @Operation(summary = "장소 수정 이력 조회")
    @GetMapping("/places/{placeId}/revisions")
    public ResponseEntity<ResponseDto<List<CampusPlaceRevisionResponse>>> getRevisions(
            @PathVariable Long placeId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return ResponseEntity.ok(ResponseDto.of(
                campusPlaceService.getRevisions(placeId, page, size),
                "캠퍼스맵 수정 이력 조회 성공"
        ));
    }

    @Operation(summary = "신규 장소 등록")
    @PostMapping("/places")
    public ResponseEntity<ResponseDto<CampusPlaceResponse>> createPlace(
            @AuthenticationPrincipal Member member,
            @Valid @RequestBody CampusPlaceCreateRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ResponseDto.of(campusPlaceService.createPlace(member, request), "캠퍼스맵 장소 등록 성공"));
    }

    @Operation(summary = "장소 정보 수정")
    @PutMapping("/places/{placeId}")
    public ResponseEntity<ResponseDto<CampusPlaceResponse>> updatePlace(
            @AuthenticationPrincipal Member member,
            @PathVariable Long placeId,
            @Valid @RequestBody CampusPlaceUpdateRequest request
    ) {
        return ResponseEntity.ok(ResponseDto.of(
                campusPlaceService.updatePlace(member, placeId, request),
                "캠퍼스맵 장소 수정 성공"
        ));
    }

    @Operation(summary = "특정 버전으로 되돌리기")
    @PostMapping("/places/{placeId}/rollback")
    public ResponseEntity<ResponseDto<CampusPlaceResponse>> rollbackPlace(
            @AuthenticationPrincipal Member member,
            @PathVariable Long placeId,
            @Valid @RequestBody CampusPlaceRollbackRequest request
    ) {
        return ResponseEntity.ok(ResponseDto.of(
                campusPlaceService.rollbackPlace(member, placeId, request),
                "캠퍼스맵 장소 되돌리기 성공"
        ));
    }

    @Operation(summary = "장소 숨김 처리")
    @PostMapping("/places/{placeId}/archive")
    public ResponseEntity<ResponseDto<CampusPlaceResponse>> archivePlace(
            @AuthenticationPrincipal Member member,
            @PathVariable Long placeId,
            @Valid @RequestBody CampusPlaceArchiveRequest request
    ) {
        return ResponseEntity.ok(ResponseDto.of(
                campusPlaceService.archivePlace(member, placeId, request),
                "캠퍼스맵 장소 숨김 처리 성공"
        ));
    }

    @Operation(summary = "장소 이미지 업로드")
    @PostMapping(value = "/places/{placeId}/images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ResponseDto<String>> uploadImage(
            @PathVariable Long placeId,
            @RequestPart("image") MultipartFile image
    ) {
        String imageUrl = campusPlaceService.uploadPlaceImage(placeId, image);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ResponseDto.of(imageUrl, "캠퍼스맵 이미지 업로드 성공"));
    }

    @Operation(summary = "장소 이미지 조회")
    @GetMapping("/places/{placeId}/images/{imageId}")
    public ResponseEntity<byte[]> getImage(
            @PathVariable Long placeId,
            @PathVariable Long imageId
    ) {
        byte[] bytes = campusPlaceService.getPlaceImageBytes(imageId);
        MediaType contentType = campusPlaceService.getPlaceImageContentType(imageId);
        return ResponseEntity.ok()
                .contentType(contentType)
                .cacheControl(CacheControl.maxAge(1, TimeUnit.DAYS).cachePublic())
                .body(bytes);
    }

    @Operation(summary = "장소 정보 신고")
    @PostMapping("/places/{placeId}/reports")
    public ResponseEntity<ResponseDto<Long>> reportPlace(
            @AuthenticationPrincipal Member member,
            @PathVariable Long placeId,
            @Valid @RequestBody CampusPlaceReportRequest request
    ) {
        Long reportId = campusPlaceService.reportPlace(member, placeId, request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ResponseDto.of(reportId, "캠퍼스맵 장소 신고 접수 성공"));
    }

    @Operation(summary = "초기 캠퍼스맵 데이터 시드 (관리자 전용)")
    @PostMapping("/admin/seed")
    public ResponseEntity<ResponseDto<Map<String, Integer>>> seedPlaces(
            @AuthenticationPrincipal Member member,
            @Valid @RequestBody List<CampusPlaceSeedItem> items
    ) {
        return ResponseEntity.ok(ResponseDto.of(
                campusPlaceService.seedPlaces(member, items),
                "캠퍼스맵 초기 데이터 시드 성공"
        ));
    }

    @Operation(summary = "관리자 장소 목록 조회")
    @GetMapping("/admin/places")
    public ResponseEntity<ResponseDto<List<CampusPlaceResponse>>> getAdminPlaces(
            @RequestParam(defaultValue = "ALL") String status
    ) {
        return ResponseEntity.ok(ResponseDto.of(
                campusPlaceService.getAdminPlaces(status),
                "캠퍼스맵 관리자 장소 목록 조회 성공"
        ));
    }

    @Operation(summary = "관리자 숨김 장소 복구")
    @PostMapping("/admin/places/{placeId}/restore")
    public ResponseEntity<ResponseDto<CampusPlaceResponse>> restorePlace(
            @AuthenticationPrincipal Member member,
            @PathVariable Long placeId
    ) {
        return ResponseEntity.ok(ResponseDto.of(
                campusPlaceService.restorePlace(member, placeId),
                "캠퍼스맵 장소 복구 성공"
        ));
    }

    @Operation(summary = "관리자 신고 목록 조회")
    @GetMapping("/admin/reports")
    public ResponseEntity<ResponseDto<List<CampusPlaceAdminReportResponse>>> getAdminReports(
            @RequestParam(defaultValue = "ALL") String status
    ) {
        return ResponseEntity.ok(ResponseDto.of(
                campusPlaceService.getAdminReports(status),
                "캠퍼스맵 신고 목록 조회 성공"
        ));
    }

    @Operation(summary = "관리자 신고 처리 상태 변경")
    @PatchMapping("/admin/reports/{reportId}")
    public ResponseEntity<ResponseDto<CampusPlaceAdminReportResponse>> handleAdminReport(
            @AuthenticationPrincipal Member member,
            @PathVariable Long reportId,
            @Valid @RequestBody CampusPlaceReportHandleRequest request
    ) {
        return ResponseEntity.ok(ResponseDto.of(
                campusPlaceService.handleReport(member, reportId, request.getStatus()),
                "캠퍼스맵 신고 처리 상태 변경 성공"
        ));
    }

    @Operation(summary = "관리자 최근 수정 이력 조회")
    @GetMapping("/admin/revisions")
    public ResponseEntity<ResponseDto<List<CampusPlaceAdminRevisionResponse>>> getAdminRevisions(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "30") int size
    ) {
        return ResponseEntity.ok(ResponseDto.of(
                campusPlaceService.getAdminRecentRevisions(page, size),
                "캠퍼스맵 최근 수정 이력 조회 성공"
        ));
    }
}
