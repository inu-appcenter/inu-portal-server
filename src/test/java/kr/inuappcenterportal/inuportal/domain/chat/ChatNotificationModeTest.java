package kr.inuappcenterportal.inuportal.domain.chat;

import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatRoomMember;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatNotificationMode;
import kr.inuappcenterportal.inuportal.domain.member.model.Member;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.lang.reflect.Field;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ChatNotificationModeTest {

    @ParameterizedTest
    @CsvSource({
            "NORMAL, NORMAL, NORMAL",
            "NORMAL, SILENT, SILENT",
            "NORMAL, OFF, OFF",
            "SILENT, NORMAL, SILENT",
            "SILENT, SILENT, SILENT",
            "SILENT, OFF, OFF",
            "OFF, NORMAL, OFF",
            "OFF, SILENT, OFF",
            "OFF, OFF, OFF"
    })
    @DisplayName("전역 모드와 방별 모드의 3x3 조합에서 OFF > SILENT > NORMAL 우선순위가 적용된다")
    void resolveEffectiveMatrix(
            ChatNotificationMode globalMode,
            ChatNotificationMode roomMode,
            ChatNotificationMode expected
    ) {
        assertThat(ChatNotificationMode.resolveEffective(globalMode, roomMode)).isEqualTo(expected);
    }

    @Test
    @DisplayName("Member 레거시 chatPushEnabled 폴백 및 양방향 동기화")
    void memberLegacyFallbackAndSync() {
        Member member = Member.builder().studentId("20250001").roles(List.of("ROLE_USER")).build();

        assertThat(member.getResolvedChatNotificationMode()).isEqualTo(ChatNotificationMode.NORMAL);

        member.updateChatNotificationMode(ChatNotificationMode.SILENT);
        assertThat(member.getResolvedChatNotificationMode()).isEqualTo(ChatNotificationMode.SILENT);
        assertThat(member.getChatPushEnabled()).isTrue();

        member.updateChatNotificationMode(ChatNotificationMode.OFF);
        assertThat(member.getResolvedChatNotificationMode()).isEqualTo(ChatNotificationMode.OFF);
        assertThat(member.getChatPushEnabled()).isFalse();

        member.setChatPushEnabled(true);
        assertThat(member.getResolvedChatNotificationMode()).isEqualTo(ChatNotificationMode.NORMAL);

        member.toggleChatPush();
        assertThat(member.getResolvedChatNotificationMode()).isEqualTo(ChatNotificationMode.OFF);
        assertThat(member.getChatPushEnabled()).isFalse();
    }

    @Test
    @DisplayName("ChatRoomMember 레거시 pushEnabled=false는 SILENT로 해석되고 양방향 동기화된다")
    void chatRoomMemberLegacyFallbackAndSync() throws Exception {
        ChatRoomMember crm = ChatRoomMember.builder().build();

        assertThat(crm.getResolvedNotificationMode()).isEqualTo(ChatNotificationMode.NORMAL);

        Field pushEnabledField = ChatRoomMember.class.getDeclaredField("pushEnabled");
        pushEnabledField.setAccessible(true);
        pushEnabledField.set(crm, false);
        assertThat(crm.getResolvedNotificationMode()).isEqualTo(ChatNotificationMode.SILENT);

        crm.updateNotificationMode(ChatNotificationMode.OFF);
        assertThat(crm.getResolvedNotificationMode()).isEqualTo(ChatNotificationMode.OFF);
        assertThat(crm.getPushEnabled()).isFalse();

        crm.updateNotificationMode(ChatNotificationMode.SILENT);
        assertThat(crm.getResolvedNotificationMode()).isEqualTo(ChatNotificationMode.SILENT);
        assertThat(crm.getPushEnabled()).isFalse();

        crm.updateNotificationMode(ChatNotificationMode.NORMAL);
        assertThat(crm.getResolvedNotificationMode()).isEqualTo(ChatNotificationMode.NORMAL);
        assertThat(crm.getPushEnabled()).isTrue();

        crm.togglePush();
        assertThat(crm.getResolvedNotificationMode()).isEqualTo(ChatNotificationMode.SILENT);
        assertThat(crm.getPushEnabled()).isFalse();
    }
}
