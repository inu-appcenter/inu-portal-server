package kr.inuappcenterportal.inuportal.domain.communitybot.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

public class CommunityPolicyDtos {

    @Schema(description = "횃불이 AI 묶음 정리(ROUNDUP) 테마 규칙")
    @Getter
    @NoArgsConstructor
    @AllArgsConstructor
    public static class RoundupThemeDto {
        @NotBlank(message = "테마 이름을 입력해 주세요.")
        @Size(max = 40, message = "테마 이름은 40자 이하로 입력해 주세요.")
        private String theme;

        @NotBlank(message = "대상 게시판을 선택해 주세요.")
        @Size(max = 30, message = "게시판 이름은 30자 이하로 입력해 주세요.")
        private String boardCategory;

        @NotNull(message = "키워드 목록을 입력해 주세요.")
        @Size(min = 1, max = 30, message = "키워드는 1개 이상 30개 이하로 입력해 주세요.")
        private List<String> keywords;

        @Size(max = 200, message = "기본 RAG 질의는 200자 이하로 입력해 주세요.")
        private String defaultRagQuery;
    }

    @Schema(description = "커뮤니티 봇·횃불이 AI 운영 정책 응답")
    @Getter
    @AllArgsConstructor
    public static class PolicyResponse {
        private int dailyPostLimit;
        private int activeStartHour;
        private int activeEndHour;
        private int campusFactRatio;
        private int aiDailyPostLimit;
        private int aiMinGapMinutes;
        private int aiPostScoreThreshold;
        private int aiPushScoreThreshold;
        private int aiActiveStartHour;
        private int aiActiveEndHour;
        private List<RoundupThemeDto> roundupThemes;
    }

    @Schema(description = "커뮤니티 봇·횃불이 AI 운영 정책 수정 요청")
    @Getter
    @NoArgsConstructor
    @AllArgsConstructor
    public static class UpdatePolicyRequest {
        @Min(0) @Max(50)
        private int dailyPostLimit;

        @Min(0) @Max(23)
        private int activeStartHour;

        @Min(0) @Max(23)
        private int activeEndHour;

        @Min(0) @Max(100)
        private int campusFactRatio;

        @Min(0) @Max(20)
        private int aiDailyPostLimit;

        @Min(0) @Max(720)
        private int aiMinGapMinutes;

        @Min(50) @Max(95)
        private int aiPostScoreThreshold;

        @Min(50) @Max(100)
        private int aiPushScoreThreshold;

        @Min(0) @Max(23)
        private int aiActiveStartHour;

        @Min(0) @Max(23)
        private int aiActiveEndHour;

        @Valid
        @NotNull
        private List<RoundupThemeDto> roundupThemes;
    }

    @Schema(description = "커뮤니티 봇·횃불이 AI 마스터 스위치 수정 요청")
    @Getter
    @NoArgsConstructor
    @AllArgsConstructor
    public static class UpdateFlagsRequest {
        private Boolean postEnabled;
        private Boolean replyEnabled;
        private Boolean aiPostEnabled;
    }

    @Schema(description = "관리자 정책 요약 응답 (마스터 스위치 + 정책 + 오늘 발행량)")
    @Getter
    @AllArgsConstructor
    public static class PolicyOverviewResponse {
        private Map<String, Boolean> flags;
        private PolicyResponse policy;
        private long todayBotPosts;
        private long todayAiPosts;
    }

    @Schema(description = "에이전트 런타임용 허용 게시판")
    @Getter
    @AllArgsConstructor
    public static class RuntimeCategoryDto {
        private String name;
        private String guide;
    }

    @Schema(description = "inu-agent-core 내부 통합 런타임 설정 응답")
    @Getter
    @AllArgsConstructor
    public static class RuntimeConfigResponse {
        private Map<String, Boolean> flags;
        private List<RuntimeCategoryDto> botCategories;
        private List<RuntimeCategoryDto> aiCategories;
        private PolicyResponse policy;
    }
}
