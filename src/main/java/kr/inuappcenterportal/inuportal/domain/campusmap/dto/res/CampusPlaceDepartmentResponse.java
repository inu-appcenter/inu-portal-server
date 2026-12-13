package kr.inuappcenterportal.inuportal.domain.campusmap.dto.res;

import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class CampusPlaceDepartmentResponse {
    private String code;
    private String name;
    private String homepageUrl;
    private String noticeUrl;
    private boolean noticeAvailable;
}
