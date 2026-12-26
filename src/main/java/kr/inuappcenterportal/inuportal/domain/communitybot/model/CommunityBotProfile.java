package kr.inuappcenterportal.inuportal.domain.communitybot.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import kr.inuappcenterportal.inuportal.domain.member.model.Member;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "community_bot_profile")
public class CommunityBotProfile {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 40)
    private String code;

    @Column(name = "display_name", nullable = false, length = 60)
    private String displayName;

    @Column(name = "persona_role", nullable = false, length = 60)
    private String personaRole;

    @Column(name = "tone_prompt", nullable = false, length = 500)
    private String tonePrompt;

    @Column(name = "preferred_categories", nullable = false, length = 200)
    private String preferredCategories;

    @Column(name = "daily_post_limit", nullable = false)
    private Integer dailyPostLimit;

    @Column(name = "daily_reply_limit", nullable = false)
    private Integer dailyReplyLimit;

    @Column(nullable = false)
    private Boolean enabled;

    @Column(name = "allow_bot_seed_reply", nullable = false)
    private Boolean allowBotSeedReply;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "member_id", nullable = false, unique = true)
    private Member member;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @Builder
    public CommunityBotProfile(
            String code,
            String displayName,
            String personaRole,
            String tonePrompt,
            String preferredCategories,
            Integer dailyPostLimit,
            Integer dailyReplyLimit,
            Boolean enabled,
            Boolean allowBotSeedReply,
            Member member
    ) {
        this.code = code;
        this.displayName = displayName;
        this.personaRole = personaRole;
        this.tonePrompt = tonePrompt;
        this.preferredCategories = preferredCategories;
        this.dailyPostLimit = dailyPostLimit != null ? dailyPostLimit : 1;
        this.dailyReplyLimit = dailyReplyLimit != null ? dailyReplyLimit : 2;
        this.enabled = enabled != null ? enabled : true;
        this.allowBotSeedReply = allowBotSeedReply != null ? allowBotSeedReply : true;
        this.member = member;
    }

    public void update(
            String displayName,
            String personaRole,
            String tonePrompt,
            String preferredCategories,
            Integer dailyPostLimit,
            Integer dailyReplyLimit,
            Boolean enabled,
            Boolean allowBotSeedReply
    ) {
        if (displayName != null && !displayName.isBlank()) {
            this.displayName = displayName.trim();
        }
        if (personaRole != null && !personaRole.isBlank()) {
            this.personaRole = personaRole.trim();
        }
        if (tonePrompt != null && !tonePrompt.isBlank()) {
            this.tonePrompt = tonePrompt.trim();
        }
        if (preferredCategories != null && !preferredCategories.isBlank()) {
            this.preferredCategories = preferredCategories.trim();
        }
        if (dailyPostLimit != null) {
            this.dailyPostLimit = Math.max(0, dailyPostLimit);
        }
        if (dailyReplyLimit != null) {
            this.dailyReplyLimit = Math.max(0, dailyReplyLimit);
        }
        if (enabled != null) {
            this.enabled = enabled;
        }
        if (allowBotSeedReply != null) {
            this.allowBotSeedReply = allowBotSeedReply;
        }
    }

    public void toggleEnabled() {
        this.enabled = !Boolean.TRUE.equals(this.enabled);
    }

    @PrePersist
    private void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        this.createdAt = now;
        this.updatedAt = now;
    }

    @PreUpdate
    private void onUpdate() {
        this.updatedAt = LocalDateTime.now();
    }
}
