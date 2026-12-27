package kr.inuappcenterportal.inuportal.domain.dataverify.dto;

import kr.inuappcenterportal.inuportal.domain.dataverify.enums.DataVerifyMode;
import kr.inuappcenterportal.inuportal.domain.dataverify.model.DataVerificationTarget;
import lombok.Builder;
import lombok.Getter;

import java.time.LocalDateTime;

@Getter
@Builder
public class DataVerificationTargetResponseDto {

    private Long id;
    private String domain;
    private String targetKey;
    private DataVerifyMode mode;
    private String strategy;
    private Long rotationCursor;
    private Integer batchSize;
    private String sourcePathPattern;
    private String sourcePathPatternsJson;
    private String sourceKeywordsJson;
    private String sourceSpecsJson;
    private Integer maxPages;
    private Boolean deepVerifyEnabled;
    private Integer deepVerifyMaxItems;
    private String lastContentHash;
    private LocalDateTime lastVerifiedAt;
    private String lastRunStatus;
    private LocalDateTime lastRunAt;
    private String lastErrorDetail;
    private Integer intervalDays;
    private Boolean enabled;

    public static DataVerificationTargetResponseDto from(DataVerificationTarget target) {
        return DataVerificationTargetResponseDto.builder()
                .id(target.getId())
                .domain(target.getDomain())
                .targetKey(target.getTargetKey())
                .mode(target.getMode())
                .strategy(target.getStrategy() != null ? target.getStrategy() : "CORPUS_SOURCE")
                .rotationCursor(target.getRotationCursor() != null ? target.getRotationCursor() : 0L)
                .batchSize(target.getBatchSize() != null ? target.getBatchSize() : 12)
                .sourcePathPattern(target.getSourcePathPattern())
                .sourcePathPatternsJson(target.getSourcePathPatternsJson())
                .sourceKeywordsJson(target.getSourceKeywordsJson())
                .sourceSpecsJson(target.getSourceSpecsJson())
                .maxPages(target.getMaxPages())
                .deepVerifyEnabled(target.getDeepVerifyEnabled())
                .deepVerifyMaxItems(target.getDeepVerifyMaxItems())
                .lastContentHash(target.getLastContentHash())
                .lastVerifiedAt(target.getLastVerifiedAt())
                .lastRunStatus(target.getLastRunStatus())
                .lastRunAt(target.getLastRunAt())
                .lastErrorDetail(target.getLastErrorDetail())
                .intervalDays(target.getIntervalDays())
                .enabled(target.getEnabled())
                .build();
    }
}
