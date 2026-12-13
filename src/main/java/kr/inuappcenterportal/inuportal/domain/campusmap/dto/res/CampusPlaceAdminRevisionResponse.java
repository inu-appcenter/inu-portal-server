package kr.inuappcenterportal.inuportal.domain.campusmap.dto.res;

import kr.inuappcenterportal.inuportal.domain.campusmap.enums.RevisionActionType;
import kr.inuappcenterportal.inuportal.domain.campusmap.model.CampusPlace;
import kr.inuappcenterportal.inuportal.domain.campusmap.model.CampusPlaceRevision;
import lombok.Builder;
import lombok.Getter;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Getter
@Builder
public class CampusPlaceAdminRevisionResponse {
    private Long id;
    private Long placeId;
    private String placeName;
    private String locationLabel;
    private Integer currentPlaceVersion;
    private Integer version;
    private RevisionActionType actionType;
    private Integer rolledBackFromVersion;
    private List<Map<String, Object>> diff;
    private String editSummary;
    private String authorNickname;
    private LocalDateTime createdAt;

    public static CampusPlaceAdminRevisionResponse of(CampusPlaceRevision revision, CampusPlace place) {
        return CampusPlaceAdminRevisionResponse.builder()
                .id(revision.getId())
                .placeId(revision.getPlaceId())
                .placeName(place != null ? place.getName() : "(삭제됨)")
                .locationLabel(place != null ? place.getLocationLabel() : "")
                .currentPlaceVersion(place != null ? place.getCurrentVersion() : null)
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
