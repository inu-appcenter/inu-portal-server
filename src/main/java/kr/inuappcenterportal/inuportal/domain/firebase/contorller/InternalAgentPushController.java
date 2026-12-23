package kr.inuappcenterportal.inuportal.domain.firebase.contorller;

import jakarta.validation.Valid;
import kr.inuappcenterportal.inuportal.domain.firebase.dto.InternalAgentPushRequestDto;
import kr.inuappcenterportal.inuportal.domain.firebase.enums.FcmMessageType;
import kr.inuappcenterportal.inuportal.domain.firebase.service.FcmService;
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
 * 에이전트 서버(inu-agent-core)가 생성한 선톡을 기존 FcmService로 전달하는 내부 푸시 게이트웨이.
 * 인증: X-Internal-Secret 헤더와 agent.server.internal-secret의 상수 시간 비교.
 */
@Slf4j
@RestController
@RequestMapping("/internal/push")
public class InternalAgentPushController {

    private final FcmService fcmService;
    private final String internalSecret;

    public InternalAgentPushController(
            FcmService fcmService,
            @Value("${agent.server.internal-secret:}") String internalSecret
    ) {
        this.fcmService = fcmService;
        this.internalSecret = internalSecret == null ? "" : internalSecret.trim();
    }

    @PostMapping("/agent")
    public ResponseEntity<Map<String, Object>> sendAgentProactivePush(
            @RequestHeader(value = "X-Internal-Secret", defaultValue = "") String providedSecret,
            @Valid @RequestBody InternalAgentPushRequestDto request
    ) {
        if (!isAuthorized(providedSecret)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("ok", false, "error", "unauthorized"));
        }

        String resolvedPath = request.resolvePath();
        // FCM 발송은 외부 HTTP 호출이므로 트랜잭션 없이 FcmService에 위임한다.
        fcmService.sendDailyBriefNotification(
                request.memberId(),
                request.title(),
                request.body(),
                FcmMessageType.AGENT_PROACTIVE,
                resolvedPath
        );
        log.info("agent_proactive_push memberId={} messageId={} path={}",
                request.memberId(), request.messageId(), resolvedPath);
        return ResponseEntity.ok(Map.of("ok", true, "path", resolvedPath));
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
