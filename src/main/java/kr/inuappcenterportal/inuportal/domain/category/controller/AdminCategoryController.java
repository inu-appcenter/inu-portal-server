package kr.inuappcenterportal.inuportal.domain.category.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import kr.inuappcenterportal.inuportal.domain.category.dto.AdminCategoryDtos.AdminCategoryResponse;
import kr.inuappcenterportal.inuportal.domain.category.dto.AdminCategoryDtos.CreateCategoryRequest;
import kr.inuappcenterportal.inuportal.domain.category.dto.AdminCategoryDtos.RenameCategoryRequest;
import kr.inuappcenterportal.inuportal.domain.category.dto.AdminCategoryDtos.UpdateCategoryBotPolicyRequest;
import kr.inuappcenterportal.inuportal.domain.category.service.AdminCategoryService;
import kr.inuappcenterportal.inuportal.global.dto.ResponseDto;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "Admin Categories", description = "관리자 커뮤니티 게시판 관리 API")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/admin/categories")
public class AdminCategoryController {

    private final AdminCategoryService adminCategoryService;

    @Operation(summary = "커뮤니티 게시판 목록 조회 (게시글 수 포함)")
    @GetMapping
    public ResponseEntity<ResponseDto<List<AdminCategoryResponse>>> listCategories() {
        return ResponseEntity.ok(ResponseDto.of(adminCategoryService.listPostCategories(), "게시판 목록 조회 성공"));
    }

    @Operation(summary = "커뮤니티 게시판 추가")
    @PostMapping
    public ResponseEntity<ResponseDto<AdminCategoryResponse>> createCategory(
            @Valid @RequestBody CreateCategoryRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ResponseDto.of(
                        adminCategoryService.createPostCategory(
                                request.getName(),
                                request.getBotPostEnabled(),
                                request.getAiPostEnabled(),
                                request.getBotGuide()
                        ),
                        "게시판 추가 성공"
                ));
    }

    @Operation(summary = "커뮤니티 게시판 이름 변경 (기존 글 및 봇 설정 함께 변경)")
    @PatchMapping("/{id}")
    public ResponseEntity<ResponseDto<AdminCategoryResponse>> renameCategory(
            @PathVariable Long id,
            @Valid @RequestBody RenameCategoryRequest request
    ) {
        return ResponseEntity.ok(ResponseDto.of(
                adminCategoryService.renamePostCategory(
                        id,
                        request.getName(),
                        request.getBotPostEnabled(),
                        request.getAiPostEnabled(),
                        request.getBotGuide()
                ),
                "게시판 이름 변경 성공"
        ));
    }

    @Operation(summary = "커뮤니티 게시판 봇/AI 발행 정책 수정")
    @PatchMapping("/{id}/bot-policy")
    public ResponseEntity<ResponseDto<AdminCategoryResponse>> updateBotPolicy(
            @PathVariable Long id,
            @Valid @RequestBody UpdateCategoryBotPolicyRequest request
    ) {
        return ResponseEntity.ok(ResponseDto.of(
                adminCategoryService.updateBotPolicy(id, request),
                "게시판 봇/AI 정책 수정 성공"
        ));
    }

    @Operation(summary = "커뮤니티 게시판 삭제 (게시글이 있으면 migrateTo 필수)")
    @DeleteMapping("/{id}")
    public ResponseEntity<ResponseDto<Void>> deleteCategory(
            @PathVariable Long id,
            @RequestParam(required = false) String migrateTo
    ) {
        adminCategoryService.deletePostCategory(id, migrateTo);
        return ResponseEntity.ok(ResponseDto.of(null, "게시판 삭제 성공"));
    }
}
