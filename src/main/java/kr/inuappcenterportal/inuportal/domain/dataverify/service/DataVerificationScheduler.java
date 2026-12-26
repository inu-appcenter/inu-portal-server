package kr.inuappcenterportal.inuportal.domain.dataverify.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.ZoneId;

@Slf4j
@Component
@RequiredArgsConstructor
public class DataVerificationScheduler {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private final DataVerificationService dataVerificationService;
    private final InuCampusMapApiSyncService inuCampusMapApiSyncService;

    @Scheduled(cron = "0 30 4 * * *", zone = "Asia/Seoul")
    public void runDueVerifications() {
        try {
            var submitted = dataVerificationService.triggerDueTargets(LocalDateTime.now(KST));
            if (!submitted.isEmpty()) {
                log.info("data_verify_scheduler submitted count={}", submitted.size());
            }
        } catch (Exception e) {
            log.warn("data_verify_scheduler error={}", e.getMessage());
        }
    }

    @Scheduled(cron = "0 0 4 * * SUN", zone = "Asia/Seoul")
    public void syncOfficialCampusMap() {
        try {
            var result = inuCampusMapApiSyncService.syncOfficialCampusMap(null);
            log.info("official_campus_map_scheduler done created={} updated={} unchanged={} imageProposals={} skipped={} failed={}",
                    result.getCreatedCount(), result.getUpdatedCount(), result.getUnchangedCount(),
                    result.getImageProposalCount(), result.getSkippedNonBuildingCount(), result.getFailedCount());
        } catch (Exception e) {
            log.warn("official_campus_map_scheduler error={}", e.getMessage());
        }
    }
}
