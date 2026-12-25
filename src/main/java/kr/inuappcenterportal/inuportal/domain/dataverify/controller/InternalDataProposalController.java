package kr.inuappcenterportal.inuportal.domain.dataverify.controller;

import kr.inuappcenterportal.inuportal.domain.dataverify.dto.VerifyCallbackRequestDto;
import kr.inuappcenterportal.inuportal.domain.dataverify.service.DataVerificationService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;

/**
 * inu-agent-core의 범용 검증 결과를 수신하는 내부 콜백 컨트롤러.
 * 인증: X-Internal-Secret 헤더와 agent.server.internal-secret 상수 시간 비교.
 */
@Slf4j
@RestController
@RequestMapping("/internal/data-proposals")
public class InternalDataProposalController {

    private final DataVerificationService dataVerificationService;
    private final String internalSecret;

    public InternalDataProposalController(
            DataVerificationService dataVerificationService,
            @Value("${agent.server.internal-secret:}") String internalSecret
    ) {
        this.dataVerificationService = dataVerificationService;
        this.internalSecret = internalSecret == null ? "" : internalSecret.trim();
    }

    @PostMapping("/callback")
    public ResponseEntity<Map<String, Object>> receiveCallback(
            @RequestHeader(value = "X-Internal-Secret", defaultValue = "") String providedSecret,
            @RequestBody(required = false) VerifyCallbackRequestDto request
    ) {
        if (!isAuthorized(providedSecret)) {
            log.warn("data_verify_callback_unauthorized");
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("ok", false, "error", "unauthorized"));
        }
        if (request == null) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(Map.of("ok", false, "error", "empty body"));
        }
        try {
            Map<String, Object> result = dataVerificationService.handleCallback(request);
            return ResponseEntity.ok(result);
        } catch (IllegalArgumentException e) {
            log.warn("data_verify_callback_invalid error={}", e.getMessage());
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(Map.of("ok", false, "error", e.getMessage()));
        }
    }

    private boolean isAuthorized(String provided) {
        if (internalSecret.isEmpty() || provided == null || provided.isEmpty()) {
            return false;
        }
        return MessageDigest.isEqual(
                internalSecret.getBytes(StandardCharsets.UTF_8),
                provided.trim().getBytes(StandardCharsets.UTF_8)
        );
    }
}
