package kr.inuappcenterportal.inuportal.domain.campusmap.dto.res;

import kr.inuappcenterportal.inuportal.domain.campusmap.enums.RevisionActionType;
import kr.inuappcenterportal.inuportal.domain.campusmap.model.CampusPlaceRevision;
import lombok.Builder;
import lombok.Getter;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Getter
@Builder
public class CampusPlaceRevisionResponse {
    private Long id;
    private Long placeId;
    private Integer version;
    private RevisionActionType actionType;
    private Integer rolledBackFromVersion;
    private List<Map<String, Object>> diff;
    private String editSummary;
    private String authorNickname;
    private LocalDateTime createdAt;

    public static CampusPlaceRevisionResponse from(CampusPlaceRevision revision) {
        return CampusPlaceRevisionResponse.builder()
                .id(revision.getId())
                .placeId(revision.getPlaceId())
                .version(revision.getVersion())
                .actionType(revision.getActionType())
                .rolledBackFromVersion(revision.getRolledBackFromVersion())
                .diff(revision.getDiff())
                .editSummary(revision.getEditSummary())
                .authorNickname(revision.getAuthorNickname())
                .createdAt(revision.getCreateDate())
                .build();
    }
}
