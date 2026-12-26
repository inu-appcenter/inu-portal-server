package kr.inuappcenterportal.inuportal.domain.dataverify.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import kr.inuappcenterportal.inuportal.domain.dataverify.enums.DataProposalAction;
import kr.inuappcenterportal.inuportal.domain.dataverify.enums.DataProposalConfidence;
import kr.inuappcenterportal.inuportal.domain.dataverify.enums.DataProposalStatus;
import kr.inuappcenterportal.inuportal.global.model.BaseTimeEntity;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(
        name = "data_proposal",
        indexes = {
                @Index(name = "idx_data_proposal_domain_status", columnList = "domain, status"),
                @Index(name = "idx_data_proposal_domain_entity_status", columnList = "domain, target_entity_id, status")
        }
)
public class DataProposal extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "job_id", nullable = false, length = 128)
    private String jobId;

    @Column(name = "target_id")
    private Long targetId;

    @Column(name = "dedup_key", nullable = false, unique = true, length = 64)
    private String dedupKey;

    @Column(nullable = false, length = 64)
    private String domain;

    @Enumerated(EnumType.STRING)
    @Column(name = "action_type", nullable = false, length = 20)
    private DataProposalAction actionType;

    @Column(name = "target_entity_id")
    private Long targetEntityId;

    @Column(name = "previous_value_json", columnDefinition = "TEXT")
    private String previousValueJson;

    @Column(name = "proposed_value_json", columnDefinition = "TEXT")
    private String proposedValueJson;

    @Column(name = "source_url", nullable = false, length = 1024)
    private String sourceUrl;

    @Column(name = "crawled_at", length = 64)
    private String crawledAt;

    @Column(name = "content_hash", nullable = false, length = 64)
    private String contentHash;

    @Column(name = "evidence_quote", nullable = false, columnDefinition = "TEXT")
    private String evidenceQuote;

    @Column(name = "quote_verified", nullable = false)
    private Boolean quoteVerified;

    @Column(nullable = false, length = 500)
    private String reason;

    @Column(name = "uncertainty_note", length = 500)
    private String uncertaintyNote;

    @Column(name = "deep_verified")
    private Boolean deepVerified;

    @Column(name = "deep_trace_steps")
    private Integer deepTraceSteps;

    @Column(name = "deep_trace_json", columnDefinition = "TEXT")
    private String deepTraceJson;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private DataProposalConfidence confidence;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private DataProposalStatus status;

    @Column(name = "reviewed_by_id")
    private Long reviewedById;

    @Column(name = "reviewed_by_nickname", length = 60)
    private String reviewedByNickname;

    @Column(name = "reviewed_at")
    private LocalDateTime reviewedAt;

    @Column(name = "review_note", length = 500)
    private String reviewNote;

    @Version
    private Long version;

    @Builder
    public DataProposal(
            String jobId,
            Long targetId,
            String dedupKey,
            String domain,
            DataProposalAction actionType,
            Long targetEntityId,
            String previousValueJson,
            String proposedValueJson,
            String sourceUrl,
            String crawledAt,
            String contentHash,
            String evidenceQuote,
            Boolean quoteVerified,
            String reason,
            String uncertaintyNote,
            Boolean deepVerified,
            Integer deepTraceSteps,
            String deepTraceJson,
            DataProposalConfidence confidence,
            DataProposalStatus status
    ) {
        this.jobId = jobId;
        this.targetId = targetId;
        this.dedupKey = dedupKey;
        this.domain = domain;
        this.actionType = actionType;
        this.targetEntityId = targetEntityId;
        this.previousValueJson = previousValueJson;
        this.proposedValueJson = proposedValueJson;
        this.sourceUrl = sourceUrl;
        this.crawledAt = crawledAt;
        this.contentHash = contentHash;
        this.evidenceQuote = evidenceQuote != null ? evidenceQuote : "";
        this.quoteVerified = Boolean.TRUE.equals(quoteVerified);
        this.reason = reason != null ? reason : "";
        this.uncertaintyNote = uncertaintyNote;
        this.deepVerified = Boolean.TRUE.equals(deepVerified);
        this.deepTraceSteps = deepTraceSteps != null && deepTraceSteps > 0 ? deepTraceSteps : 0;
        this.deepTraceJson = deepTraceJson;
        this.confidence = confidence != null ? confidence : DataProposalConfidence.MEDIUM;
        this.status = status != null ? status : DataProposalStatus.PENDING;
    }

    public boolean isPending() {
        return this.status == DataProposalStatus.PENDING;
    }

    public void approve(Long reviewerId, String reviewerNickname, String note, LocalDateTime at) {
        if (!isPending()) {
            throw new IllegalStateException("대기 중(PENDING) 상태의 제안만 승인할 수 있습니다.");
        }
        this.status = DataProposalStatus.APPROVED;
        this.reviewedById = reviewerId;
        this.reviewedByNickname = reviewerNickname;
        this.reviewNote = note;
        this.reviewedAt = at;
    }

    public void reject(Long reviewerId, String reviewerNickname, String note, LocalDateTime at) {
        if (!isPending()) {
            throw new IllegalStateException("대기 중(PENDING) 상태의 제안만 거절할 수 있습니다.");
        }
        this.status = DataProposalStatus.REJECTED;
        this.reviewedById = reviewerId;
        this.reviewedByNickname = reviewerNickname;
        this.reviewNote = note;
        this.reviewedAt = at;
    }

    public void supersede(String note, LocalDateTime at) {
        if (!isPending()) {
            return;
        }
        this.status = DataProposalStatus.SUPERSEDED;
        this.reviewNote = note;
        this.reviewedAt = at;
    }
}
