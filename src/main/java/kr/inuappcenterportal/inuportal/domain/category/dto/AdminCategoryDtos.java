package kr.inuappcenterportal.inuportal.domain.category.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

public class AdminCategoryDtos {

    @Schema(description = "관리자 게시판(카테고리) 응답")
    @Getter
    @AllArgsConstructor
    public static class AdminCategoryResponse {
        private Long id;
        private String name;
        private long postCount;
        private boolean botPostEnabled;
        private boolean aiPostEnabled;
        private String botGuide;

        public AdminCategoryResponse(Long id, String name, long postCount) {
            this(id, name, postCount, false, false, null);
        }
    }

    @Schema(description = "게시판 생성 요청")
    @Getter
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CreateCategoryRequest {
        @NotBlank(message = "게시판 이름을 입력해 주세요.")
        @Size(max = 30, message = "게시판 이름은 30자 이하로 입력해 주세요.")
        private String name;

        private Boolean botPostEnabled;
        private Boolean aiPostEnabled;

        @Size(max = 120, message = "분류 가이드는 120자 이하로 입력해 주세요.")
        private String botGuide;

        public CreateCategoryRequest(String name) {
            this(name, null, null, null);
        }
    }

    @Schema(description = "게시판 이름 변경 요청")
    @Getter
    @NoArgsConstructor
    @AllArgsConstructor
    public static class RenameCategoryRequest {
        @NotBlank(message = "새 게시판 이름을 입력해 주세요.")
        @Size(max = 30, message = "게시판 이름은 30자 이하로 입력해 주세요.")
        private String name;

        private Boolean botPostEnabled;
        private Boolean aiPostEnabled;

        @Size(max = 120, message = "분류 가이드는 120자 이하로 입력해 주세요.")
        private String botGuide;

        public RenameCategoryRequest(String name) {
            this(name, null, null, null);
        }
    }

    @Schema(description = "게시판 봇/AI 발행 정책 수정 요청")
    @Getter
    @NoArgsConstructor
    @AllArgsConstructor
    public static class UpdateCategoryBotPolicyRequest {
        private Boolean botPostEnabled;
        private Boolean aiPostEnabled;

        @Size(max = 120, message = "분류 가이드는 120자 이하로 입력해 주세요.")
        private String botGuide;
    }
}
