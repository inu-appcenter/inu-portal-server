package kr.inuappcenterportal.inuportal.domain.agent.recipe;

import com.fasterxml.jackson.databind.ObjectMapper;
import kr.inuappcenterportal.inuportal.domain.agent.enums.AgentReminderRepeatType;
import kr.inuappcenterportal.inuportal.domain.agent.model.AgentReminder;
import kr.inuappcenterportal.inuportal.domain.agent.repository.AgentReminderRepository;
import kr.inuappcenterportal.inuportal.domain.firebase.enums.FcmMessageType;
import kr.inuappcenterportal.inuportal.domain.firebase.service.FcmService;
import kr.inuappcenterportal.inuportal.domain.member.model.Member;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AgentRecipeRunnerTest {

    private static final String RECIPE = "{\"goal\":\"장학 새 글\",\"steps\":[{\"tool\":\"search_notices\"}]}";

    private AgentReminderRepository repository;
    private AgentRecipeClient client;
    private FcmService fcmService;
    private AgentRecipeRunner runner;
    private AgentReminder reminder;

    @BeforeEach
    void setUp() throws Exception {
        repository = mock(AgentReminderRepository.class);
        client = mock(AgentRecipeClient.class);
        fcmService = mock(FcmService.class);
        runner = new AgentRecipeRunner(repository, client, fcmService, new ObjectMapper(),
                mock(PlatformTransactionManager.class), Runnable::run);

        Member member = Member.builder().studentId("202100001").roles(List.of("ROLE_USER")).build();
        Field id = Member.class.getDeclaredField("id");
        id.setAccessible(true);
        id.set(member, 1L);
        reminder = AgentReminder.builder().member(member).title("장학 새 글").targetTime("08:00")
                .repeatType(AgentReminderRepeatType.EVERYDAY).targetTool("AGENT_RECIPE")
                .toolParamsJson(RECIPE).route("/agent").enabled(true).build();
        when(repository.findById(7L)).thenReturn(Optional.of(reminder));
    }

    private void runWith(AgentRecipeRunResult result) {
        when(client.run(eq(7L), eq(1L), eq(RECIPE), anyBoolean())).thenReturn(result);
        runner.submit(7L, false);
    }

    @Test
    @DisplayName("notify=true면 결과 제목·본문으로 발송하고 SENT를 남긴다")
    void notifies() {
        runWith(new AgentRecipeRunResult(true, "장학 새 글", "· 2학기 장학", null, "ok", null, ""));
        verify(fcmService).sendDailyBriefNotification(1L, "장학 새 글", "· 2학기 장학",
                FcmMessageType.AGENT_CUSTOM_REMINDER, "/agent");
        assertThat(reminder.getLastStatus()).isEqualTo(AgentRecipe.STATUS_SENT);
        assertThat(reminder.isEnabled()).isTrue();
    }

    @Test
    @DisplayName("notify=false면 보내지 않고 EMPTY를 남긴다")
    void skipsWhenNothingNew() {
        runWith(new AgentRecipeRunResult(false, null, null, null, "empty", null, "새 항목 없음"));
        verifyNoInteractions(fcmService);
        assertThat(reminder.getLastStatus()).isEqualTo(AgentRecipe.STATUS_EMPTY);
    }

    @Test
    @DisplayName("failed면 작업을 끄고 멈춤 알림을 보낸다")
    void disablesOnFailure() {
        runWith(new AgentRecipeRunResult(false, null, null, null, "failed", null, "연속 실패 3회"));
        assertThat(reminder.isEnabled()).isFalse();
        assertThat(reminder.getLastStatus()).isEqualTo(AgentRecipe.STATUS_STOPPED);
        verify(fcmService).sendDailyBriefNotification(eq(1L), eq(AgentRecipeRunner.STOPPED_TITLE), contains("장학 새 글"),
                eq(FcmMessageType.AGENT_CUSTOM_REMINDER), eq("/agent"));
    }

    @Test
    @DisplayName("다시 만든 레시피가 오면 toolParamsJson을 바꾼다")
    void replacesRecipe() {
        runWith(new AgentRecipeRunResult(true, "t", "b", null, "recompiled",
                Map.of("goal", "장학 새 글", "steps", List.of(Map.of("tool", "api_getDepartmentNotices"))), ""));
        assertThat(reminder.getToolParamsJson()).contains("api_getDepartmentNotices");
    }

    @Test
    @DisplayName("에이전트 서버 호출이 실패하면 ERROR만 남기고 보내지 않는다")
    void clientError() {
        when(client.run(anyLong(), anyLong(), anyString(), anyBoolean())).thenThrow(new RuntimeException("timeout"));
        runner.submit(7L, false);
        verifyNoInteractions(fcmService);
        assertThat(reminder.getLastStatus()).isEqualTo(AgentRecipe.STATUS_ERROR);
        assertThat(reminder.isEnabled()).isTrue();
    }
}
