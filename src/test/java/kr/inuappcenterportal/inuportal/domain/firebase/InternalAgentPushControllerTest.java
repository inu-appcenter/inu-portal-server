package kr.inuappcenterportal.inuportal.domain.firebase;

import kr.inuappcenterportal.inuportal.domain.firebase.contorller.InternalAgentPushController;
import kr.inuappcenterportal.inuportal.domain.firebase.dto.InternalAgentPushRequestDto;
import kr.inuappcenterportal.inuportal.domain.firebase.enums.FcmMessageType;
import kr.inuappcenterportal.inuportal.domain.firebase.service.FcmService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class InternalAgentPushControllerTest {

    @Test
    void rejectsWhenSecretMissingOrMismatchOrUnconfigured() {
        FcmService fcmService = mock(FcmService.class);
        InternalAgentPushController controller = new InternalAgentPushController(fcmService, "shared-secret");
        InternalAgentPushRequestDto req = new InternalAgentPushRequestDto(1L, "장학 안내", "마감 임박", 10L, null);

        assertEquals(HttpStatus.UNAUTHORIZED, controller.sendAgentProactivePush("", req).getStatusCode());
        assertEquals(HttpStatus.UNAUTHORIZED, controller.sendAgentProactivePush("wrong", req).getStatusCode());

        InternalAgentPushController unconfigured = new InternalAgentPushController(fcmService, "");
        assertEquals(HttpStatus.UNAUTHORIZED, unconfigured.sendAgentProactivePush("shared-secret", req).getStatusCode());

        verifyNoInteractions(fcmService);
    }

    @Test
    void sendsPushWithNormalizedPathForMessageIdAndFallback() {
        FcmService fcmService = mock(FcmService.class);
        InternalAgentPushController controller = new InternalAgentPushController(fcmService, "shared-secret");

        InternalAgentPushRequestDto withId = new InternalAgentPushRequestDto(7L, "장학금 공지", "신청 마감 3일 전", 1042L, null);
        ResponseEntity<Map<String, Object>> res1 = controller.sendAgentProactivePush("shared-secret", withId);
        assertEquals(HttpStatus.OK, res1.getStatusCode());
        assertEquals("/ai?messageId=1042", res1.getBody().get("path"));
        verify(fcmService).sendDailyBriefNotification(
                7L, "장학금 공지", "신청 마감 3일 전", FcmMessageType.AGENT_PROACTIVE, "/ai?messageId=1042"
        );

        InternalAgentPushRequestDto withoutId = new InternalAgentPushRequestDto(7L, "아침 브리핑", "오늘 일정 요약", null, null);
        ResponseEntity<Map<String, Object>> res2 = controller.sendAgentProactivePush("shared-secret", withoutId);
        assertEquals(HttpStatus.OK, res2.getStatusCode());
        assertEquals("/ai", res2.getBody().get("path"));
        verify(fcmService).sendDailyBriefNotification(
                7L, "아침 브리핑", "오늘 일정 요약", FcmMessageType.AGENT_PROACTIVE, "/ai"
        );

        InternalAgentPushRequestDto explicitPath = new InternalAgentPushRequestDto(7L, "커스텀", "본문", 99L, "/ai?messageId=99&tab=all");
        assertEquals("/ai?messageId=99&tab=all", explicitPath.resolvePath());
    }
}
