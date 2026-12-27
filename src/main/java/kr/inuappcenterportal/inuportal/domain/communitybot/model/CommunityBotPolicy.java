package kr.inuappcenterportal.inuportal.domain.communitybot.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "community_bot_policy")
public class CommunityBotPolicy {

    public static final long SINGLETON_ID = 1L;

    @Id
    private Long id = SINGLETON_ID;

    @Column(name = "daily_post_limit", nullable = false)
    private int dailyPostLimit = 20;

    @Column(name = "active_start_hour", nullable = false)
    private int activeStartHour = 8;

    @Column(name = "active_end_hour", nullable = false)
    private int activeEndHour = 2;

    @Column(name = "campus_fact_ratio", nullable = false)
    private int campusFactRatio = 35;

    @Column(name = "ai_daily_post_limit", nullable = false)
    private int aiDailyPostLimit = 4;

    @Column(name = "ai_min_gap_minutes", nullable = false)
    private int aiMinGapMinutes = 120;

    @Column(name = "ai_post_score_threshold", nullable = false)
    private int aiPostScoreThreshold = 75;

    @Column(name = "ai_push_score_threshold", nullable = false)
    private int aiPushScoreThreshold = 88;

    @Column(name = "ai_active_start_hour", nullable = false)
    private int aiActiveStartHour = 8;

    @Column(name = "ai_active_end_hour", nullable = false)
    private int aiActiveEndHour = 22;

    @Lob
    @Column(name = "roundup_themes_json", columnDefinition = "TEXT", nullable = false)
    private String roundupThemesJson;

    @Builder
    public CommunityBotPolicy(
            Long id,
            int dailyPostLimit,
            int activeStartHour,
            int activeEndHour,
            int campusFactRatio,
            int aiDailyPostLimit,
            int aiMinGapMinutes,
            int aiPostScoreThreshold,
            int aiPushScoreThreshold,
            int aiActiveStartHour,
            int aiActiveEndHour,
            String roundupThemesJson
    ) {
        this.id = id != null ? id : SINGLETON_ID;
        this.dailyPostLimit = dailyPostLimit;
        this.activeStartHour = activeStartHour;
        this.activeEndHour = activeEndHour;
        this.campusFactRatio = campusFactRatio;
        this.aiDailyPostLimit = aiDailyPostLimit;
        this.aiMinGapMinutes = aiMinGapMinutes;
        this.aiPostScoreThreshold = aiPostScoreThreshold;
        this.aiPushScoreThreshold = aiPushScoreThreshold;
        this.aiActiveStartHour = aiActiveStartHour;
        this.aiActiveEndHour = aiActiveEndHour;
        this.roundupThemesJson = roundupThemesJson;
    }

    public void update(
            int dailyPostLimit,
            int activeStartHour,
            int activeEndHour,
            int campusFactRatio,
            int aiDailyPostLimit,
            int aiMinGapMinutes,
            int aiPostScoreThreshold,
            int aiPushScoreThreshold,
            int aiActiveStartHour,
            int aiActiveEndHour,
            String roundupThemesJson
    ) {
        this.dailyPostLimit = dailyPostLimit;
        this.activeStartHour = activeStartHour;
        this.activeEndHour = activeEndHour;
        this.campusFactRatio = campusFactRatio;
        this.aiDailyPostLimit = aiDailyPostLimit;
        this.aiMinGapMinutes = aiMinGapMinutes;
        this.aiPostScoreThreshold = aiPostScoreThreshold;
        this.aiPushScoreThreshold = aiPushScoreThreshold;
        this.aiActiveStartHour = aiActiveStartHour;
        this.aiActiveEndHour = aiActiveEndHour;
        this.roundupThemesJson = roundupThemesJson;
    }

    public void updateRoundupThemesJson(String roundupThemesJson) {
        this.roundupThemesJson = roundupThemesJson;
    }
}
