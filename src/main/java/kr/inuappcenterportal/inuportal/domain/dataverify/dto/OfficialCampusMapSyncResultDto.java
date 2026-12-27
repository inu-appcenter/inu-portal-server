package kr.inuappcenterportal.inuportal.domain.dataverify.dto;

import lombok.Builder;
import lombok.Getter;

import java.time.LocalDateTime;

@Getter
@Builder
public class OfficialCampusMapSyncResultDto {
    private int fetchedCount;
    private int createdCount;
    private int updatedCount;
    private int unchangedCount;
    private int imageProposalCount;
    private int skippedNonBuildingCount;
    private int failedCount;
    private LocalDateTime executedAt;
}
