package kr.inuappcenterportal.inuportal.domain.dataverify.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

@Getter
@NoArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class VerifyCallbackRequestDto {

    private String jobId;
    private String domain;
    private String status;
    private String latestContentHash;
    private List<ProposalItem> proposals;
    private String errorDetail;

    @Getter
    @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ProposalItem {
        private String action;
        private String targetId;
        private Map<String, Object> previousValue;
        private Map<String, Object> proposedValue;
        private EvidenceItem evidence;
        private String reason;
        private String uncertaintyNote;
        private String confidence;
        private String dedupKey;
        private Boolean deepVerified;
        private Integer deepTraceSteps;
        private List<String> deepTrace;
    }

    @Getter
    @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class EvidenceItem {
        private String sourceUrl;
        private String crawledAt;
        private String contentHash;
        private String quote;
        private Boolean quoteVerified;
    }
}
