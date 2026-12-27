package kr.inuappcenterportal.inuportal.domain.communitybot.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;

public class CommunityBotDtos {

    @Getter
    @NoArgsConstructor
    public static class CreateRequest {
        @NotBlank @Size(max = 40)
        private String code;
        @NotBlank @Size(max = 60)
        private String displayName;
        @NotBlank @Size(max = 60)
        private String personaRole;
        @NotBlank @Size(max = 500)
        private String tonePrompt;
        @NotBlank @Size(max = 200)
        private String preferredCategories;
        @Min(0)
        private Integer dailyPostLimit;
        @Min(0)
        private Integer dailyReplyLimit;
        private Boolean enabled;
        private Boolean allowBotSeedReply;
    }

    @Getter
    @NoArgsConstructor
    public static class UpdateRequest {
        @Size(max = 60)
        private String displayName;
        @Size(max = 60)
        private String personaRole;
        @Size(max = 500)
        private String tonePrompt;
        @Size(max = 200)
        private String preferredCategories;
        @Min(0)
        private Integer dailyPostLimit;
        @Min(0)
        private Integer dailyReplyLimit;
        private Boolean enabled;
        private Boolean allowBotSeedReply;
    }

    @Getter
    @NoArgsConstructor
    public static class InternalPostRequest {
        @NotBlank
        private String personaCode;
        @NotBlank @Size(max = 255)
        private String title;
        @NotBlank @Size(max = 2000)
        private String content;
        @NotBlank
        private String category;
        private Boolean anonymous = true;
    }

    @Getter
    @NoArgsConstructor
    public static class InternalReplyRequest {
        @NotBlank
        private String personaCode;
        private Long postId;
        @NotBlank @Size(max = 1000)
        private String content;
        private Boolean anonymous = true;
    }

    @Getter
    @NoArgsConstructor
    public static class InternalReReplyRequest {
        @NotBlank
        private String personaCode;
        private Long replyId;
        @NotBlank @Size(max = 1000)
        private String content;
        private Boolean anonymous = true;
    }

    public record BotAdminResponse(
            Long id,
            String code,
            String displayName,
            String personaRole,
            String tonePrompt,
            String preferredCategories,
            Integer dailyPostLimit,
            Integer dailyReplyLimit,
            Boolean enabled,
            Boolean allowBotSeedReply,
            Long memberId,
            long todayPostCount,
            long todayReplyCount,
            long totalPostCount,
            long totalReplyCount,
            String updatedAt
    ) {}

    public record BotConfigResponse(
            String code,
            String displayName,
            String personaRole,
            String tonePrompt,
            String preferredCategories,
            Integer dailyPostLimit,
            Integer dailyReplyLimit,
            Boolean allowBotSeedReply,
            long todayPostCount,
            long todayReplyCount
    ) {}

    public record BotActivityItem(
            String type,
            Long id,
            Long postId,
            String category,
            String title,
            String content,
            String createdAt
    ) {}

    public record BotActivityResponse(
            Long botId,
            String code,
            String displayName,
            java.util.List<BotActivityItem> posts,
            java.util.List<BotActivityItem> replies
    ) {}

    public record CandidatePostResponse(
            Long postId,
            String category,
            String title,
            String content,
            String createdAt,
            long replyCount,
            boolean authorIsBot,
            String authorBotCode,
            long botReplyCount
    ) {}
}
