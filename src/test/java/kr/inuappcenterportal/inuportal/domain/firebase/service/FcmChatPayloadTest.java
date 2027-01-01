package kr.inuappcenterportal.inuportal.domain.firebase.service;

import com.google.firebase.messaging.MulticastMessage;
import kr.inuappcenterportal.inuportal.domain.firebase.dto.ChatPushPayload;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class FcmChatPayloadTest {

    private final FcmService fcmService = new FcmService(
            null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null
    );

    @Test
    @DisplayName("일반 채팅 푸시는 Android data-only + HIGH, iOS priority 10 + sound + badge로 생성된다")
    void normalChatPayload() throws Exception {
        ChatPushPayload payload = ChatPushPayload.builder()
                .title("캡스톤 팀방")
                .body("민수: 내일 회의 2시 맞나요?")
                .senderName("민수")
                .rawMessage("내일 회의 2시 맞나요?")
                .chatRoomId(42L)
                .isGroup(true)
                .isMuted(false)
                .sentAt(1700000000000L)
                .badgeCount(5)
                .build();

        MulticastMessage message = fcmService.createChatMessage(List.of("token-1"), payload);

        Map<String, String> data = getField(message, "data");
        assertThat(data)
                .containsEntry("type", "CHAT")
                .containsEntry("chatRoomId", "42")
                .containsEntry("chatRoomName", "캡스톤 팀방")
                .containsEntry("messageText", "민수: 내일 회의 2시 맞나요?")
                .containsEntry("senderName", "민수")
                .containsEntry("rawMessage", "내일 회의 2시 맞나요?")
                .containsEntry("isGroup", "true")
                .containsEntry("sentAt", "1700000000000")
                .containsEntry("muted", "false")
                .containsEntry("path", "/chat/42");

        Object apnsConfig = getField(message, "apnsConfig");
        Map<String, String> headers = getField(apnsConfig, "headers");
        assertThat(headers)
                .containsEntry("apns-push-type", "alert")
                .containsEntry("apns-priority", "10");

        Map<String, Object> apnsPayload = getField(apnsConfig, "payload");
        @SuppressWarnings("unchecked")
        Map<String, Object> apsFields = (Map<String, Object>) apnsPayload.get("aps");
        assertThat(apsFields)
                .containsEntry("thread-id", "42")
                .containsEntry("sound", "default")
                .containsEntry("badge", 5)
                .doesNotContainKey("interruption-level");
    }

    @Test
    @DisplayName("무음 채팅 푸시는 Android HIGH 유지, iOS priority 5 + interruption-level passive + sound 생략으로 생성된다")
    void silentChatPayload() throws Exception {
        ChatPushPayload payload = ChatPushPayload.builder()
                .title("민수")
                .body("자료 보냈어요")
                .senderName("민수")
                .rawMessage("자료 보냈어요")
                .chatRoomId(7L)
                .isGroup(false)
                .isMuted(true)
                .sentAt(1700000001000L)
                .badgeCount(2)
                .build();

        MulticastMessage message = fcmService.createChatMessage(List.of("token-1"), payload);

        Map<String, String> data = getField(message, "data");
        assertThat(data)
                .containsEntry("muted", "true")
                .containsEntry("isGroup", "false");

        Object apnsConfig = getField(message, "apnsConfig");
        Map<String, String> headers = getField(apnsConfig, "headers");
        assertThat(headers)
                .containsEntry("apns-push-type", "alert")
                .containsEntry("apns-priority", "5");

        Map<String, Object> apnsPayload = getField(apnsConfig, "payload");
        @SuppressWarnings("unchecked")
        Map<String, Object> apsFields = (Map<String, Object>) apnsPayload.get("aps");
        assertThat(apsFields)
                .containsEntry("thread-id", "7")
                .containsEntry("interruption-level", "passive")
                .containsEntry("badge", 2)
                .doesNotContainKey("sound");
    }

    @SuppressWarnings("unchecked")
    private <T> T getField(Object target, String name) throws Exception {
        Class<?> current = target.getClass();
        while (current != null) {
            try {
                Field f = current.getDeclaredField(name);
                f.setAccessible(true);
                return (T) f.get(target);
            } catch (NoSuchFieldException ignored) {
                current = current.getSuperclass();
            }
        }
        StringBuilder fields = new StringBuilder();
        for (Field f : target.getClass().getDeclaredFields()) {
            fields.append(f.getName()).append(", ");
        }
        throw new NoSuchFieldException(name + " in " + target.getClass().getName() + " (available: " + fields + ")");
    }
}
