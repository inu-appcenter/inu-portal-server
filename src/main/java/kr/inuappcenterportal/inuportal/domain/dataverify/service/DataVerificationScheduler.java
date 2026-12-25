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
}
