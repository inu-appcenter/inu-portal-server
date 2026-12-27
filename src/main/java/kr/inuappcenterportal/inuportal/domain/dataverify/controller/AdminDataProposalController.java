package kr.inuappcenterportal.inuportal.domain.dataverify.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import kr.inuappcenterportal.inuportal.domain.dataverify.dto.DataProposalApproveRequestDto;
import kr.inuappcenterportal.inuportal.domain.dataverify.dto.DataProposalRejectRequestDto;
import kr.inuappcenterportal.inuportal.domain.dataverify.dto.DataProposalResponseDto;
import kr.inuappcenterportal.inuportal.domain.dataverify.dto.DataVerificationTargetResponseDto;
import kr.inuappcenterportal.inuportal.domain.dataverify.dto.DataVerificationTargetUpdateRequestDto;
import kr.inuappcenterportal.inuportal.domain.dataverify.dto.DataVerifyTriggerRequestDto;
import kr.inuappcenterportal.inuportal.domain.dataverify.dto.OfficialCampusMapSyncResultDto;
import kr.inuappcenterportal.inuportal.domain.dataverify.enums.DataProposalConfidence;
import kr.inuappcenterportal.inuportal.domain.dataverify.enums.DataProposalStatus;
import kr.inuappcenterportal.inuportal.domain.dataverify.service.DataVerificationService;
import kr.inuappcenterportal.inuportal.domain.dataverify.service.InuCampusMapApiSyncService;
import kr.inuappcenterportal.inuportal.domain.member.model.Member;
import kr.inuappcenterportal.inuportal.global.dto.ResponseDto;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/admin")
@Tag(name = "AdminDataVerify", description = "데이터 자동 검증 및 제안 승인 관리자 API")
public class AdminDataProposalController {

    private final DataVerificationService dataVerificationService;
    private final InuCampusMapApiSyncService inuCampusMapApiSyncService;

    @Operation(summary = "데이터 검증 제안 목록 조회")
    @GetMapping("/data-proposals")
    public ResponseEntity<ResponseDto<Page<DataProposalResponseDto>>> getProposals(
            @RequestParam(required = false) String domain,
            @RequestParam(required = false) DataProposalStatus status,
            @RequestParam(required = false) Boolean quoteVerified,
            @RequestParam(required = false) Boolean deepVerified,
            @RequestParam(required = false) DataProposalConfidence confidence,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return ResponseEntity.ok(ResponseDto.of(
                dataVerificationService.getProposals(domain, status, quoteVerified, deepVerified, confidence, page, size),
                "데이터 검증 제안 목록 조회 성공"
        ));
    }

    @Operation(summary = "데이터 검증 제안 승인 및 반영")
    @PostMapping("/data-proposals/{proposalId}/approve")
    public ResponseEntity<ResponseDto<DataProposalResponseDto>> approve(
            @AuthenticationPrincipal Member admin,
            @PathVariable Long proposalId,
            @Valid @RequestBody(required = false) DataProposalApproveRequestDto request
    ) {
        Map<String, Object> override = request != null ? request.getOverrideValue() : null;
        String note = request != null ? request.getReviewNote() : null;
        return ResponseEntity.ok(ResponseDto.of(
                dataVerificationService.approveProposal(admin, proposalId, override, note),
                "데이터 검증 제안 승인 성공"
        ));
    }

    @Operation(summary = "데이터 검증 제안 거절")
    @PostMapping("/data-proposals/{proposalId}/reject")
    public ResponseEntity<ResponseDto<DataProposalResponseDto>> reject(
            @AuthenticationPrincipal Member admin,
            @PathVariable Long proposalId,
            @Valid @RequestBody(required = false) DataProposalRejectRequestDto request
    ) {
        String note = request != null ? request.getReviewNote() : null;
        return ResponseEntity.ok(ResponseDto.of(
                dataVerificationService.rejectProposal(admin, proposalId, note),
                "데이터 검증 제안 거절 성공"
        ));
    }

    @Operation(summary = "점검 타깃 목록 조회")
    @GetMapping("/data-verify/targets")
    public ResponseEntity<ResponseDto<List<DataVerificationTargetResponseDto>>> getTargets() {
        return ResponseEntity.ok(ResponseDto.of(
                dataVerificationService.getTargets().stream()
                        .map(DataVerificationTargetResponseDto::from)
                        .toList(),
                "점검 타깃 목록 조회 성공"
        ));
    }

    @Operation(summary = "캠퍼스맵 초기 점검 타깃 시드")
    @PostMapping("/data-verify/targets/seed")
    public ResponseEntity<ResponseDto<DataVerificationTargetResponseDto>> seedCampusMapTarget() {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ResponseDto.of(
                        DataVerificationTargetResponseDto.from(dataVerificationService.seedCampusMapTarget()),
                        "캠퍼스맵 점검 타깃 등록 성공"
                ));
    }

    @Operation(summary = "점검 타깃 설정 수정")
    @PatchMapping("/data-verify/targets/{targetKey}")
    public ResponseEntity<ResponseDto<DataVerificationTargetResponseDto>> updateTarget(
            @PathVariable String targetKey,
            @Valid @RequestBody DataVerificationTargetUpdateRequestDto request
    ) {
        return ResponseEntity.ok(ResponseDto.of(
                DataVerificationTargetResponseDto.from(dataVerificationService.updateTarget(targetKey, request)),
                "점검 타깃 설정 수정 성공"
        ));
    }

    @Operation(summary = "점검 타깃 수동 1회 실행")
    @PostMapping("/data-verify/trigger")
    public ResponseEntity<ResponseDto<Map<String, Object>>> trigger(
            @Valid @RequestBody DataVerifyTriggerRequestDto request
    ) {
        if (request == null || request.getTargetKey() == null || request.getTargetKey().isBlank()) {
            throw new IllegalArgumentException("targetKey는 필수입니다.");
        }
        boolean force = Boolean.TRUE.equals(request.getForce());
        Map<String, Object> result = dataVerificationService.triggerByTargetKey(request.getTargetKey().trim(), force);
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(ResponseDto.of(result, "데이터 검증 잡 요청 성공"));
    }

    @Operation(summary = "공식 캠퍼스맵(739) 수동 동기화")
    @PostMapping("/data-verify/campus-map/sync-official")
    public ResponseEntity<ResponseDto<OfficialCampusMapSyncResultDto>> syncOfficialCampusMap(
            @AuthenticationPrincipal Member admin
    ) {
        return ResponseEntity.ok(ResponseDto.of(
                inuCampusMapApiSyncService.syncOfficialCampusMap(admin),
                "공식 캠퍼스맵 동기화 완료"
        ));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ResponseDto<Object>> handleBadRequest(IllegalArgumentException e) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ResponseDto.of(null, e.getMessage()));
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<ResponseDto<Object>> handleConflict(IllegalStateException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ResponseDto.of(null, e.getMessage()));
    }
}
