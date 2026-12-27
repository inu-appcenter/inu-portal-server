package kr.inuappcenterportal.inuportal.domain.dataverify.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import kr.inuappcenterportal.inuportal.domain.dataverify.enums.DataVerifyMode;
import kr.inuappcenterportal.inuportal.global.model.BaseTimeEntity;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "data_verification_target")
public class DataVerificationTarget extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 64)
    private String domain;

    @Column(name = "target_key", nullable = false, unique = true, length = 120)
    private String targetKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private DataVerifyMode mode;

    @Column(name = "strategy", length = 30)
    private String strategy;

    @Column(name = "rotation_cursor")
    private Long rotationCursor;

    @Column(name = "batch_size")
    private Integer batchSize;

    @Column(name = "source_path_pattern", nullable = false, length = 500)
    private String sourcePathPattern;

    @Column(name = "source_path_patterns_json", columnDefinition = "TEXT")
    private String sourcePathPatternsJson;

    @Column(name = "source_keywords_json", columnDefinition = "TEXT")
    private String sourceKeywordsJson;

    @Column(name = "source_specs_json", columnDefinition = "TEXT")
    private String sourceSpecsJson;

    @Column(name = "max_pages")
    private Integer maxPages;

    @Column(name = "deep_verify_enabled")
    private Boolean deepVerifyEnabled;

    @Column(name = "deep_verify_max_items")
    private Integer deepVerifyMaxItems;

    @Column(name = "last_content_hash", length = 128)
    private String lastContentHash;

    @Column(name = "last_verified_at")
    private LocalDateTime lastVerifiedAt;

    @Column(name = "last_run_status", length = 30)
    private String lastRunStatus;

    @Column(name = "last_run_at")
    private LocalDateTime lastRunAt;

    @Column(name = "last_error_detail", length = 500)
    private String lastErrorDetail;

    @Column(name = "interval_days", nullable = false)
    private Integer intervalDays;

    @Column(nullable = false)
    private Boolean enabled;

    @Builder
    public DataVerificationTarget(
            String domain,
            String targetKey,
            DataVerifyMode mode,
            String strategy,
            Long rotationCursor,
            Integer batchSize,
            String sourcePathPattern,
            String sourcePathPatternsJson,
            String sourceKeywordsJson,
            String sourceSpecsJson,
            Integer maxPages,
            Boolean deepVerifyEnabled,
            Integer deepVerifyMaxItems,
            String lastContentHash,
            LocalDateTime lastVerifiedAt,
            Integer intervalDays,
            Boolean enabled
    ) {
        this.domain = domain;
        this.targetKey = targetKey;
        this.mode = mode != null ? mode : DataVerifyMode.BOTH;
        this.strategy = (strategy != null && !strategy.isBlank()) ? strategy.trim().toUpperCase() : "CORPUS_SOURCE";
        this.rotationCursor = rotationCursor != null && rotationCursor >= 0 ? rotationCursor : 0L;
        this.batchSize = batchSize != null && batchSize > 0 ? Math.min(batchSize, 100) : 100;
        this.sourcePathPattern = sourcePathPattern;
        this.sourcePathPatternsJson = sourcePathPatternsJson;
        this.sourceKeywordsJson = sourceKeywordsJson;
        this.sourceSpecsJson = sourceSpecsJson;
        this.maxPages = maxPages != null && maxPages > 0 ? Math.min(maxPages, 20) : 5;
        this.deepVerifyEnabled = deepVerifyEnabled != null ? deepVerifyEnabled : false;
        this.deepVerifyMaxItems = deepVerifyMaxItems != null && deepVerifyMaxItems > 0
                ? Math.min(deepVerifyMaxItems, 5)
                : 3;
        this.lastContentHash = lastContentHash;
        this.lastVerifiedAt = lastVerifiedAt;
        this.intervalDays = intervalDays != null && intervalDays > 0 ? intervalDays : 7;
        this.enabled = enabled != null ? enabled : true;
    }

    public boolean isDue(LocalDateTime now) {
        if (!Boolean.TRUE.equals(this.enabled)) {
            return false;
        }
        if (this.lastVerifiedAt == null) {
            return true;
        }
        return !this.lastVerifiedAt.plusDays(this.intervalDays).isAfter(now);
    }

    public void markVerified(String contentHash, LocalDateTime verifiedAt) {
        if (contentHash != null && !contentHash.isBlank()) {
            this.lastContentHash = contentHash;
        }
        this.lastVerifiedAt = verifiedAt;
    }

    public void recordRunResult(String status, String errorDetail, LocalDateTime runAt) {
        this.lastRunStatus = status;
        this.lastErrorDetail = errorDetail;
        this.lastRunAt = runAt;
    }

    public void advanceCursor(Long nextCursor) {
        this.rotationCursor = (nextCursor != null && nextCursor >= 0) ? nextCursor : 0L;
    }

    public boolean isEntityDriven() {
        return "ENTITY_DRIVEN".equalsIgnoreCase(this.strategy);
    }

    public void updateConfig(
            String strategy,
            Long rotationCursor,
            Integer batchSize,
            String sourceSpecsJson,
            Integer maxPages,
            Integer intervalDays,
            Boolean enabled,
            Boolean deepVerifyEnabled,
            Integer deepVerifyMaxItems
    ) {
        if (strategy != null && !strategy.isBlank()) {
            String norm = strategy.trim().toUpperCase();
            if (!"CORPUS_SOURCE".equals(norm) && !"ENTITY_DRIVEN".equals(norm)) {
                throw new IllegalArgumentException("strategy는 CORPUS_SOURCE 또는 ENTITY_DRIVEN이어야 합니다.");
            }
            this.strategy = norm;
        }
        if (rotationCursor != null) {
            if (rotationCursor < 0) {
                throw new IllegalArgumentException("rotationCursor는 0 이상이어야 합니다.");
            }
            this.rotationCursor = rotationCursor;
        }
        if (batchSize != null) {
            if (batchSize < 1 || batchSize > 100) {
                throw new IllegalArgumentException("batchSize는 1~100 범위여야 합니다.");
            }
            this.batchSize = batchSize;
        }
        if (sourceSpecsJson != null) {
            this.sourceSpecsJson = sourceSpecsJson;
        }
        if (maxPages != null) {
            if (maxPages < 1 || maxPages > 20) {
                throw new IllegalArgumentException("maxPages는 1~20 범위여야 합니다.");
            }
            this.maxPages = maxPages;
        }
        if (intervalDays != null) {
            if (intervalDays < 1 || intervalDays > 365) {
                throw new IllegalArgumentException("intervalDays는 1~365 범위여야 합니다.");
            }
            this.intervalDays = intervalDays;
        }
        if (enabled != null) {
            this.enabled = enabled;
        }
        if (deepVerifyEnabled != null) {
            this.deepVerifyEnabled = deepVerifyEnabled;
        }
        if (deepVerifyMaxItems != null) {
            if (deepVerifyMaxItems < 1 || deepVerifyMaxItems > 5) {
                throw new IllegalArgumentException("deepVerifyMaxItems는 1~5 범위여야 합니다.");
            }
            this.deepVerifyMaxItems = deepVerifyMaxItems;
        }
    }
}
