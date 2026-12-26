package kr.inuappcenterportal.inuportal.domain.dataverify.dto;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import kr.inuappcenterportal.inuportal.domain.dataverify.enums.DataProposalAction;
import kr.inuappcenterportal.inuportal.domain.dataverify.enums.DataProposalConfidence;
import kr.inuappcenterportal.inuportal.domain.dataverify.enums.DataProposalStatus;
import kr.inuappcenterportal.inuportal.domain.dataverify.model.DataProposal;
import lombok.Builder;
import lombok.Getter;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Getter
@Builder
public class DataProposalResponseDto {

    private Long id;
    private String jobId;
    private Long targetId;
    private String domain;
    private DataProposalAction action;
    private Long targetEntityId;
    private Map<String, Object> previousValue;
    private Map<String, Object> proposedValue;
    private EvidenceDto evidence;
    private String reason;
    private String uncertaintyNote;
    private boolean deepVerified;
    private int deepTraceSteps;
    private List<String> deepTrace;
    private DataProposalConfidence confidence;
    private DataProposalStatus status;
    private Long reviewedById;
    private String reviewedByNickname;
    private LocalDateTime reviewedAt;
    private String reviewNote;
    private LocalDateTime createdAt;

    @Getter
    @Builder
    public static class EvidenceDto {
        private String sourceUrl;
        private String crawledAt;
        private String contentHash;
        private String quote;
        private boolean quoteVerified;
    }

    public static DataProposalResponseDto from(DataProposal proposal, ObjectMapper objectMapper) {
        return DataProposalResponseDto.builder()
                .id(proposal.getId())
                .jobId(proposal.getJobId())
                .targetId(proposal.getTargetId())
                .domain(proposal.getDomain())
                .action(proposal.getActionType())
                .targetEntityId(proposal.getTargetEntityId())
                .previousValue(parseMap(proposal.getPreviousValueJson(), objectMapper))
                .proposedValue(parseMap(proposal.getProposedValueJson(), objectMapper))
                .evidence(EvidenceDto.builder()
                        .sourceUrl(proposal.getSourceUrl())
                        .crawledAt(proposal.getCrawledAt())
                        .contentHash(proposal.getContentHash())
                        .quote(proposal.getEvidenceQuote())
                        .quoteVerified(Boolean.TRUE.equals(proposal.getQuoteVerified()))
                        .build())
                .reason(proposal.getReason())
                .uncertaintyNote(proposal.getUncertaintyNote())
                .deepVerified(Boolean.TRUE.equals(proposal.getDeepVerified()))
                .deepTraceSteps(proposal.getDeepTraceSteps() != null ? proposal.getDeepTraceSteps() : 0)
                .deepTrace(parseStringList(proposal.getDeepTraceJson(), objectMapper))
                .confidence(proposal.getConfidence())
                .status(proposal.getStatus())
                .reviewedById(proposal.getReviewedById())
                .reviewedByNickname(proposal.getReviewedByNickname())
                .reviewedAt(proposal.getReviewedAt())
                .reviewNote(proposal.getReviewNote())
                .createdAt(proposal.getCreateDate())
                .build();
    }

    private static Map<String, Object> parseMap(String json, ObjectMapper objectMapper) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(json, new TypeReference<Map<String, Object>>() {});
        } catch (Exception e) {
            return null;
        }
    }

    private static List<String> parseStringList(String json, ObjectMapper objectMapper) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            List<String> parsed = objectMapper.readValue(json, new TypeReference<List<String>>() {});
            return parsed != null ? parsed : List.of();
        } catch (Exception e) {
            return List.of();
        }
    }
}
