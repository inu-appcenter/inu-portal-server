package kr.inuappcenterportal.inuportal.domain.agent.recipe;

import com.fasterxml.jackson.databind.ObjectMapper;
import kr.inuappcenterportal.inuportal.domain.agent.model.AgentReminder;
import kr.inuappcenterportal.inuportal.domain.agent.repository.AgentReminderRepository;
import kr.inuappcenterportal.inuportal.domain.firebase.enums.FcmMessageType;
import kr.inuappcenterportal.inuportal.domain.firebase.service.FcmService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.concurrent.Executor;

/**
 * AGENT_RECIPE 작업 실행: 에이전트 서버를 부르고(최대 60초) 결과에 따라 푸시·상태 기록·작업 끄기를 한다.
 * 매분 도는 스케줄러를 막지 않도록 별도 실행기에서 돈다. DB 트랜잭션은 HTTP 호출 앞뒤로 짧게 나눈다.
 */
@Slf4j
@Component
public class AgentRecipeRunner {

    static final String STOPPED_TITLE = "에이전트 작업이 멈췄어요";

    private final AgentReminderRepository agentReminderRepository;
    private final AgentRecipeClient client;
    private final FcmService fcmService;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate tx;
    private final Executor executor;

    public AgentRecipeRunner(
            AgentReminderRepository agentReminderRepository,
            AgentRecipeClient client,
            FcmService fcmService,
            ObjectMapper objectMapper,
            PlatformTransactionManager transactionManager,
            @Qualifier("agentJobExecutor") Executor executor
    ) {
        this.agentReminderRepository = agentReminderRepository;
        this.client = client;
        this.fcmService = fcmService;
        this.objectMapper = objectMapper;
        this.tx = new TransactionTemplate(transactionManager);
        this.executor = executor;
    }

    /** 스케줄러·테스트 발송에서 부른다. 바로 돌아오고 실제 실행은 실행기에서 한다. */
    public void submit(Long reminderId, boolean manual) {
        executor.execute(() -> {
            try {
                run(reminderId, manual);
            } catch (Exception e) {
                log.error("[AgentRecipeRunner] 실행 오류: reminderId={}, error={}", reminderId, e.getMessage(), e);
            }
        });
    }

    record Snapshot(Long memberId, String recipeJson, String route, String title) {}

    void run(Long reminderId, boolean manual) {
        Snapshot snap = tx.execute(status -> agentReminderRepository.findById(reminderId)
                .filter(r -> AgentRecipe.is(r.getTargetTool()))
                .map(r -> new Snapshot(r.getMember().getId(), r.getToolParamsJson(), r.getRoute(), r.getTitle()))
                .orElse(null));
        if (snap == null) {
            return;
        }

        AgentRecipeRunResult result;
        try {
            result = client.run(reminderId, snap.memberId(), snap.recipeJson(), manual);
        } catch (Exception e) {
            log.warn("[AgentRecipeRunner] 에이전트 서버 호출 실패: reminderId={}, error={}", reminderId, e.getMessage());
            tx.executeWithoutResult(status -> agentReminderRepository.findById(reminderId)
                    .ifPresent(r -> r.recordRun(AgentRecipe.STATUS_ERROR)));
            return;
        }
        apply(reminderId, snap, result);
    }

    void apply(Long reminderId, Snapshot snap, AgentRecipeRunResult result) {
        String newRecipe = null;
        if (result.recipe() != null && !result.recipe().isEmpty()) {
            try {
                newRecipe = objectMapper.writeValueAsString(result.recipe());
            } catch (Exception e) {
                log.warn("[AgentRecipeRunner] 새 레시피 직렬화 실패: reminderId={}", reminderId);
            }
        }
        final String recipeToSave = newRecipe;
        String lastStatus = result.failed() ? AgentRecipe.STATUS_STOPPED
                : result.shouldNotify() ? AgentRecipe.STATUS_SENT
                : "skipped".equalsIgnoreCase(result.status()) ? null
                : "error".equalsIgnoreCase(result.status()) ? AgentRecipe.STATUS_ERROR
                : AgentRecipe.STATUS_EMPTY;

        tx.executeWithoutResult(status -> agentReminderRepository.findById(reminderId).ifPresent(r -> {
            if (recipeToSave != null) {
                r.replaceRecipe(recipeToSave);
            }
            if (lastStatus != null) {
                r.recordRun(lastStatus);
            }
            if (result.failed()) {
                r.toggleEnabled(false);
            }
        }));

        if (result.failed()) {
            fcmService.sendDailyBriefNotification(snap.memberId(), STOPPED_TITLE,
                    String.format("'%s' 작업이 여러 번 실패해서 껐어요. 에이전트에서 다시 만들어 주세요.", snap.title()),
                    FcmMessageType.AGENT_CUSTOM_REMINDER, snap.route());
            log.info("[AgentRecipeRunner] 연속 실패로 작업 끔: reminderId={}, detail={}", reminderId, result.detail());
            return;
        }
        if (!result.shouldNotify()) {
            log.info("[AgentRecipeRunner] 알림 없음: reminderId={}, status={}", reminderId, result.status());
            return;
        }
        String title = result.title() != null && !result.title().isBlank() ? result.title() : snap.title();
        String body = result.body() != null && !result.body().isBlank() ? result.body() : "확인할 내용이 있어요.";
        fcmService.sendDailyBriefNotification(snap.memberId(), title, body,
                FcmMessageType.AGENT_CUSTOM_REMINDER, snap.route());
        log.info("[AgentRecipeRunner] 작업 알림 발송: reminderId={}, status={}", reminderId, result.status());
    }
}
