package kr.inuappcenterportal.inuportal.domain.firebase.service;

import com.google.firebase.messaging.*;
import kr.inuappcenterportal.inuportal.domain.department.enums.Department;
import kr.inuappcenterportal.inuportal.domain.firebase.dto.AdminNotificationDispatch;
import kr.inuappcenterportal.inuportal.domain.firebase.dto.ChatPushPayload;
import kr.inuappcenterportal.inuportal.domain.firebase.dto.LiveActivityStartPush;
import kr.inuappcenterportal.inuportal.domain.firebase.dto.TrackedNotificationDispatch;
import kr.inuappcenterportal.inuportal.domain.firebase.dto.req.AdminNotificationRequest;
import kr.inuappcenterportal.inuportal.domain.firebase.dto.req.LiveActivityTokenRequestDto;
import kr.inuappcenterportal.inuportal.domain.firebase.dto.req.TokenRequestDto;
import kr.inuappcenterportal.inuportal.domain.firebase.dto.res.AdminNotificationResponse;
import kr.inuappcenterportal.inuportal.domain.firebase.dto.res.NotificationReadStats;
import kr.inuappcenterportal.inuportal.domain.firebase.dto.res.NotificationResponse;
import kr.inuappcenterportal.inuportal.domain.firebase.enums.AdminNotificationSubFilter;
import kr.inuappcenterportal.inuportal.domain.firebase.enums.AdminNotificationTargetType;
import kr.inuappcenterportal.inuportal.domain.firebase.enums.FcmMessageType;
import kr.inuappcenterportal.inuportal.domain.firebase.enums.NotificationReadSource;
import kr.inuappcenterportal.inuportal.domain.firebase.event.TrackedNotificationDispatchEvent;
import kr.inuappcenterportal.inuportal.domain.firebase.model.FcmMessage;
import kr.inuappcenterportal.inuportal.domain.firebase.model.FcmToken;
import kr.inuappcenterportal.inuportal.domain.firebase.model.MemberFcmMessage;
import kr.inuappcenterportal.inuportal.domain.firebase.repository.FcmMessageFailedTargetRepository;
import kr.inuappcenterportal.inuportal.domain.firebase.repository.FcmMessageRepository;
import kr.inuappcenterportal.inuportal.domain.firebase.repository.FcmTokenRepository;
import kr.inuappcenterportal.inuportal.domain.firebase.repository.MemberFcmMessageRepository;
import kr.inuappcenterportal.inuportal.domain.member.model.Member;
import kr.inuappcenterportal.inuportal.domain.member.repository.MemberRepository;
import kr.inuappcenterportal.inuportal.domain.semester.model.Semester;
import kr.inuappcenterportal.inuportal.domain.semester.repository.SemesterRepository;
import kr.inuappcenterportal.inuportal.domain.semester.service.SemesterService;
import kr.inuappcenterportal.inuportal.global.dto.ListResponseDto;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyErrorCode;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyException;
import kr.inuappcenterportal.inuportal.global.metric.FcmMetrics;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.PreparedStatement;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

@Service
@Slf4j
@RequiredArgsConstructor
public class FcmService {

    private final FcmTokenRepository fcmTokenRepository;
    private final FcmMessageRepository fcmMessageRepository;
    private final MemberFcmMessageRepository memberFcmMessageRepository;
    private final FcmAsyncExecutor fcmAsyncExecutor;
    private final FirebaseMessaging firebaseMessaging;
    private final MemberRepository memberRepository;
    private final SemesterRepository semesterRepository;
    private final SemesterService semesterService;
    private final JdbcTemplate jdbcTemplate;
    private final FcmTransactionService fcmTransactionService;
    private final FcmMetrics fcmMetrics;
    private final FcmDispatchGate fcmDispatchGate;
    private final FcmFailedTargetService fcmFailedTargetService;
    private final FcmMessageFailedTargetRepository fcmMessageFailedTargetRepository;
    private final NotificationReadStatsReader notificationReadStatsReader;
    private final ApplicationEventPublisher eventPublisher;

    private static final long UNLINKED_MEMBER_ID = -1L;
    /**
     * 청크 하나의 응답을 기다리는 상한. 초과분은 실패가 아니라 '미확인'으로 남는다.
     */
    private static final long BATCH_AWAIT_MILLIS = 60_000L;
    /**
     * 지수 백오프의 기준 간격. 재시도 n회차 대기 = BACKOFF_BASE × 2^(n-1) + 지터.
     * maxRetries=3이면 실제 대기는 1초, 2초 두 번뿐이라 선형과 값이 같다.
     * 지터가 없으면 한 청크에서 함께 실패한 토큰들이 동시에 재시도로 몰려 같은 고갈을 재현한다.
     */
    private static final long BACKOFF_BASE_MILLIS = 1000L;
    private static final int BACKOFF_JITTER_MILLIS = 500;

    @Transactional
    public void saveToken(TokenRequestDto tokenRequestDto, Long memberId) {
        FcmToken fcmToken = fcmTokenRepository.findByToken(tokenRequestDto.getToken())
                .orElse(FcmToken.builder().token(tokenRequestDto.getToken()).memberId(memberId).build());

        if (memberId != null || fcmToken.getId() == null) {
            fcmToken.updateMemberId(memberId);
        }
        fcmToken.updateTimeNow();
        fcmToken.updateDeviceType(tokenRequestDto.getDeviceType());

        if (fcmToken.getId() == null) {
            fcmTokenRepository.save(fcmToken);
        }
    }

    /**
     * 기기의 ActivityKit push-to-start 토큰을 그 기기의 FCM 토큰 행에 저장(또는 해제)한다.
     *
     * <p>로그인 전용이다({@code PUT /api/tokens/live-activity}는 SecurityConfig의 authenticated 규칙).
     * 이 토큰은 회원 시간표 기준의 수업 전 알림에만 쓰이므로 회원이 없는 기기의 토큰은 쓸 데가 없다.
     * 앱이 FCM 토큰 등록보다 먼저 호출할 수도 있으므로 행이 없으면 만든다.
     */
    @Transactional
    public void saveLiveActivityStartToken(LiveActivityTokenRequestDto requestDto, Long memberId) {
        Objects.requireNonNull(memberId, "memberId");
        FcmToken fcmToken = fcmTokenRepository.findByToken(requestDto.getToken())
                .orElse(FcmToken.builder().token(requestDto.getToken()).memberId(memberId).deviceType("IOS").build());

        fcmToken.updateMemberId(memberId);
        fcmToken.updateLiveActivityStartToken(requestDto.getLiveActivityStartToken());

        if (fcmToken.getId() == null) {
            fcmTokenRepository.save(fcmToken);
        }
    }

    @Transactional
    public void deleteToken(String token, Long memberId) {
        FcmToken fcmToken = fcmTokenRepository.findByToken(token)
                .orElseThrow(() -> new MyException(MyErrorCode.TOKEN_NOT_FOUND));

        if (memberId == null || (fcmToken.getMemberId() != null && !Objects.equals(fcmToken.getMemberId(), memberId))) {
            throw new MyException(MyErrorCode.TOKEN_NOT_FOUND);
        }

        fcmToken.clearMemberId();
    }

    @Transactional
    @Async("messageExecutor")
    public void sendToAdmin(String title, String body) {
        List<String> target = fcmTokenRepository.findAllAdminTokens();
        FcmMessage fcmMessage = saveTrackedMessage(title, body, false, target.size(), null);

        if (target.isEmpty()) {
            return;
        }

        // 관리자 토큰도 팬아웃 상한 밖에 두지 않는다. 한 번에 다 보내면 토큰 수만큼 커넥션이 동시에 열린다.
        int totalSuccess = 0;
        int totalFailure = 0;
        boolean interrupted = false;

        for (List<String> chunk : fcmDispatchGate.chunk(target)) {
            if (interrupted) {
                break;
            }
            MulticastMessage message = createMulticastMessage(chunk, title, body, null, null, null, fcmMessage.getId());
            long startNanos = System.nanoTime();
            int batchSuccess = 0;
            int batchFailure = 0;
            try {
                BatchResponse response = fcmDispatchGate.send(message);
                batchSuccess = response.getSuccessCount();
                batchFailure = response.getFailureCount();
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                interrupted = true;
                batchFailure = chunk.size();
            } catch (FirebaseMessagingException e) {
                batchFailure = chunk.size();
                log.warn("Admin notification send failed: {}", e.getMessage());
            } catch (Exception e) {
                batchFailure = chunk.size();
                log.error("Admin notification send failed unexpectedly: target={}, message={}",
                        chunk.size(), e.getMessage(), e);
            } finally {
                fcmMetrics.recordBatch("ADMIN", chunk.size(), batchSuccess, batchFailure, System.nanoTime() - startNanos);
            }
            totalSuccess += batchSuccess;
            totalFailure += batchFailure;
        }

        // 중단으로 보내지 못한 잔여분까지 실패로 계상한다. 집계 합이 대상 수와 어긋나면 안 된다.
        int unsent = target.size() - totalSuccess - totalFailure;
        if (unsent > 0) {
            totalFailure += unsent;
            log.warn("Admin notification stopped early: target={}, unsent={}", target.size(), unsent);
        }

        if (totalSuccess == 0 && totalFailure > 0) {
            fcmMessage.markFailed(totalFailure);
        } else {
            fcmMessage.updateDeliveryResult(totalSuccess, totalFailure);
        }
        log.info("Admin notification sent: target={}, success={}, failure={}",
                target.size(), totalSuccess, totalFailure);
    }

    @Transactional
    @Async("messageExecutor")
    public void sendToAll(String title, String body) {
        List<String> target = fcmTokenRepository.findAllStringTokens();
        FcmMessage fcmMessage = saveTrackedMessage(title, body, false, target.size(), null);

        if (target.isEmpty()) {
            return;
        }

        fcmAsyncExecutor.clearFailedTokens();

        // 제출 루프에 sleep을 넣어봐야 sendExecutor가 청크를 병렬 실행하므로 실제 커넥션 동시성은
        // 줄지 않고 트랜잭션만 오래 붙잡는다. 동시성은 FcmDispatchGate가 발송 시점에 묶는다.
        List<CompletableFuture<Void>> futures = new ArrayList<>();
        for (List<String> tokens : fcmDispatchGate.chunk(target)) {
            futures.add(fcmAsyncExecutor.sendMessage(tokens, body, title));
        }

        try {
            CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();
        } finally {
            List<String> failedTokens = fcmAsyncExecutor.getFailedTokensList();
            int failureCount = failedTokens.size();
            int successCount = Math.max(target.size() - failureCount, 0);

            fcmMessage.updateDeliveryResult(successCount, failureCount);
            fcmAsyncExecutor.clearFailedTokens();

            log.info("Broadcast notification finished: target={}, success={}, failure={}",
                    target.size(), successCount, failureCount);
        }
    }

    @Transactional
    @Async("messageExecutor")
    public void noticeAll(String title) {
        noticeAll(title, null);
    }

    @Transactional
    @Async("messageExecutor")
    public void noticeAll(String title, Long councilNoticeId) {
        com.google.firebase.messaging.Message.Builder messageBuilder = com.google.firebase.messaging.Message.builder()
                .setTopic("notice")
                .setNotification(
                        Notification.builder()
                                .setTitle("인천대학교 총학생회")
                                .setBody(title)
                                .build()
                )
                .putData("type", "GENERAL");
        // 라우팅 정보는 data 블록에만 포함 (총학 공지 상세는 query string ?id= 형태)
        if (councilNoticeId != null) {
            messageBuilder.putData("targetId", String.valueOf(councilNoticeId));
            messageBuilder.putData("path", "/councilnoticedetail?id=" + councilNoticeId);
        }
        com.google.firebase.messaging.Message message = messageBuilder.build();
        boolean sendFailed = false;
        try {
            firebaseMessaging.send(message);
        } catch (FirebaseMessagingException e) {
            sendFailed = true;
            log.warn("Notice topic send failed: {}", e.getMessage());
        } catch (Exception e) {
            sendFailed = true;
            log.error("Notice topic send failed unexpectedly: {}", e.getMessage(), e);
        }

        // 토픽 발송은 요청 1건으로 취급한다. 상태를 기록하지 않으면 send_status가
        // 필드 기본값 PENDING에 영구히 머물러, 유실 보정 등 PENDING을 재처리 대상으로
        // 보는 로직이 이 행을 잘못 집어간다 (#431).
        FcmMessage fcmMessage = fcmMessageRepository.save(FcmMessage.builder()
                .title("인천대학교 총학생회")
                .body(title)
                .targetId(councilNoticeId)
                .path(councilNoticeId == null ? null : "/councilnoticedetail?id=" + councilNoticeId)
                .build());
        if (sendFailed) {
            fcmMessage.markFailed(1);
        } else {
            fcmMessage.updateDeliveryResult(1, 0);
        }
    }

    @Transactional
    public Long prepareKeywordNotice(Map<String, Long> tokenAndMemberId, String title, String body, FcmMessageType fcmMessageType, Long targetId) {
        return prepareKeywordNotice(tokenAndMemberId, title, body, fcmMessageType, targetId, null);
    }

    /**
     * 발송 payload에 실리는 path를 이력에도 함께 남긴다. 알림함(NotificationResponse)이
     * 이 값을 그대로 내려주므로, 저장하지 않으면 알림함에서 누른 알림만 시스템 알림 탭과
     * 다른 화면으로 가게 된다 (키워드 공지의 경우 학교 공지 원문 링크).
     */
    @Transactional
    public Long prepareKeywordNotice(Map<String, Long> tokenAndMemberId, String title, String body, FcmMessageType fcmMessageType, Long targetId, String path) {
        if (tokenAndMemberId.isEmpty()) {
            return null;
        }

        FcmMessage fcmMessage = saveTrackedMessage(title, body, false, tokenAndMemberId.size(), targetId, path);

        List<Long> targetMemberIds = tokenAndMemberId.values().stream()
                .filter(id -> id != null && !id.equals(UNLINKED_MEMBER_ID))
                .distinct()
                .toList();

        batchInsertMemberFcmMessages(fcmMessage.getId(), targetMemberIds, fcmMessageType);

        return fcmMessage.getId();
    }

    public void dispatchKeywordNotice(Long fcmMessageId, Map<String, Long> tokenAndMemberId, String title, String body, FcmMessageType type, Long targetId) {
        dispatchKeywordNotice(fcmMessageId, tokenAndMemberId, title, body, type, targetId, null);
    }

    public void dispatchKeywordNotice(Long fcmMessageId, Map<String, Long> tokenAndMemberId, String title, String body, FcmMessageType type, Long targetId, String path) {
        if (fcmMessageId == null || tokenAndMemberId.isEmpty()) {
            return;
        }
        DeliveryResult deliveryResult = dispatchToMembersInternal(fcmMessageId, tokenAndMemberId, title, body, type, targetId, path);
        fcmTransactionService.updateFinalStatus(fcmMessageId, deliveryResult.successCount(), deliveryResult.failureCount());
    }

    @Transactional
    public AdminNotificationDispatch prepareAdminNotification(AdminNotificationRequest request) {
        NotificationTargets notificationTargets = getAdminNotificationTargets(request);
        FcmMessage fcmMessage = saveTrackedMessage(
                request.title(),
                request.content(),
                true,
                notificationTargets.tokenAndMemberId().size(),
                null
        );

        return new AdminNotificationDispatch(
                fcmMessage.getId(),
                request.title(),
                request.content(),
                Map.copyOf(notificationTargets.tokenAndMemberId()),
                List.copyOf(notificationTargets.targetMemberIds()),
                request.path()
        );
    }

    /**
     * 비동기로 실행되며, 전체 트랜잭션 없이 각 단계별로 트랜잭션을 분리하여 처리합니다.
     */
    public void sendToMembers(AdminNotificationDispatch dispatch) {
        // 1. 상태를 PROCESSING으로 변경
        fcmTransactionService.updateStatusToProcessing(dispatch.fcmMessageId());

        // 2. 수신 이력 대량 저장 (JdbcTemplate 사용)
        if (!dispatch.targetMemberIds().isEmpty()) {
            batchInsertMemberFcmMessages(dispatch.fcmMessageId(), dispatch.targetMemberIds(), FcmMessageType.GENERAL);
        }

        if (!dispatch.hasTarget()) {
            log.info("Admin member notification stored without push targets: fcmMessageId={}, memberTargets={}",
                    dispatch.fcmMessageId(), dispatch.memberTargetCount());
            fcmTransactionService.updateFinalStatus(dispatch.fcmMessageId(), 0, 0);
            return;
        }

        try {
            // 3. 실제 FCM 발송 및 실시간 카운트 업데이트
            DeliveryResult deliveryResult = dispatchToMembersInternal(
                    dispatch.fcmMessageId(),
                    dispatch.tokenAndMemberId(),
                    dispatch.title(),
                    dispatch.content(),
                    FcmMessageType.GENERAL,
                    null,
                    dispatch.path()
            );

            // 4. 최종 상태 업데이트
            fcmTransactionService.updateFinalStatus(dispatch.fcmMessageId(), deliveryResult.successCount(), deliveryResult.failureCount());

            log.info("Admin member notification finished: fcmMessageId={}, target={}, success={}, failure={}, unknown={}",
                    dispatch.fcmMessageId(), dispatch.targetCount(), deliveryResult.successCount(), deliveryResult.failureCount(), deliveryResult.unknownCount());
        } catch (Exception e) {
            log.error("Admin member notification failed: fcmMessageId={}, target={}, message={}",
                    dispatch.fcmMessageId(), dispatch.targetCount(), e.getMessage(), e);
            fcmTransactionService.markAsFailed(dispatch.fcmMessageId(), dispatch.targetCount());
        }
    }

    private void batchInsertMemberFcmMessages(Long fcmMessageId, List<Long> memberIds, FcmMessageType type) {
        List<Long> distinctIds = distinctMemberIds(memberIds);
        if (distinctIds.isEmpty()) return;

        String sql = "INSERT INTO member_fcm_message (fcm_message_id, member_id, fcm_message_type, is_read, view_count, create_date, modified_date) VALUES (?, ?, ?, ?, ?, ?, ?)";
        LocalDateTime now = LocalDateTime.now();

        jdbcTemplate.batchUpdate(sql, distinctIds, 500, (PreparedStatement ps, Long memberId) -> {
            ps.setLong(1, fcmMessageId);
            ps.setLong(2, memberId);
            ps.setString(3, type.name());
            ps.setBoolean(4, false);
            ps.setInt(5, 0);
            ps.setObject(6, now);
            ps.setObject(7, now);
        });
    }

    private DeliveryResult dispatchToMembersInternal(Long fcmMessageId, Map<String, Long> tokenAndMemberId, String title, String body, FcmMessageType type, Long targetId) {
        return dispatchToMembersInternal(fcmMessageId, tokenAndMemberId, title, body, type, targetId, null);
    }

    /**
     * 개별 토큰에 대한 재전송 로직
     */
    private DeliveryResult dispatchToMembersInternal(Long fcmMessageId, Map<String, Long> tokenAndMemberId, String title, String body, FcmMessageType type, Long targetId, String path) {
        List<String> tokens = new ArrayList<>(tokenAndMemberId.keySet());
        int successCount = 0;
        int failureCount = 0;
        int unknownCount = 0;
        int maxRetries = 3;

        // 청크 사이에 간격을 두지 않는다. 9.2.0 시절엔 버스트를 눕히려 50ms씩 쉬었지만, 9.5.0은
        // SDK가 발송 스레드(100)와 커넥션(100)에 상한을 걸고 동시 요청은 FcmDispatchGate가 묶으므로
        // 간격은 청크 수만큼 발송 시간만 늘린다.
        List<List<String>> chunks = fcmDispatchGate.chunk(tokens);
        int dispatched = 0;

        // 전달에 성공한 회원. 한 회원의 기기가 여러 대면 토큰도 여러 개인데, 그중 하나라도
        // 성공했으면 그 회원은 알림을 받은 것이므로 재시도 대상에서 빠져야 한다.
        Set<Long> deliveredMemberIds = new HashSet<>();

        for (List<String> batchTokens : chunks) {
            // 중단 요청(종료 등)을 받았으면 남은 청크는 보내지 않고 미확인으로 남긴다.
            // 그대로 진행하면 남은 청크마다 게이트에서 즉시 실패하며 에러 로그만 쌓인다.
            if (Thread.currentThread().isInterrupted()) {
                unknownCount += (tokens.size() - dispatched);
                break;
            }
            dispatched += batchTokens.size();

            int batchSuccess = 0;
            int batchFailure = 0;
            int batchUnknown = 0;
            long startNanos = System.nanoTime();

            // 재시도는 응답을 받아 실패가 확인된 토큰만 대상으로 한다.
            // 배치를 통째로 재발송하면 이미 성공한 토큰에 푸시가 중복으로 도착한다.
            List<String> pendingTokens = new ArrayList<>(batchTokens);

            for (int attempt = 1; attempt <= maxRetries && !pendingTokens.isEmpty(); attempt++) {
                MulticastMessage message = createMulticastMessage(pendingTokens, title, body, type, targetId, path, fcmMessageId);
                try {
                    BatchResponse response = fcmDispatchGate.sendAwait(message, BATCH_AWAIT_MILLIS);

                    List<SendResponse> responses = response.getResponses();
                    List<String> retryableTokens = new ArrayList<>();

                    for (int j = 0; j < responses.size(); j++) {
                        SendResponse sendResponse = responses.get(j);
                        String token = pendingTokens.get(j);

                        if (sendResponse.isSuccessful()) {
                            batchSuccess++;
                            Long deliveredMemberId = tokenAndMemberId.get(token);
                            if (deliveredMemberId != null && deliveredMemberId > 0) {
                                deliveredMemberIds.add(deliveredMemberId);
                            }
                            continue;
                        }

                        FirebaseMessagingException exception = sendResponse.getException();
                        if (attempt < maxRetries && isRetryable(exception)) {
                            retryableTokens.add(token);
                            log.warn("FCM send failed (retryable, attempt {}/{}): token={}, error={}",
                                    attempt, maxRetries, token, describe(exception));
                        } else {
                            batchFailure++;
                            log.warn("FCM send failed: token={}, error={}", token, describe(exception));
                        }
                    }

                    pendingTokens = retryableTokens;
                } catch (Exception e) {
                    // 호출 자체가 타임아웃/중단된 경우 토큰별 성공 여부를 알 수 없다.
                    // 이미 나간 요청이 있을 수 있으므로 재시도하지 않고 미확인으로 남긴다.
                    batchUnknown += pendingTokens.size();
                    log.error("FCM batch send outcome unknown for fcmMessageId={}, pending={}, attempt={}/{}: {}",
                            fcmMessageId, pendingTokens.size(), attempt, maxRetries, e.getMessage());
                    pendingTokens = List.of();
                    break;
                }

                if (!pendingTokens.isEmpty()) {
                    try {
                        Thread.sleep(backoffMillis(attempt));
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        batchUnknown += pendingTokens.size();
                        pendingTokens = List.of();
                        break;
                    }
                }
            }

            if (batchUnknown > 0) {
                log.warn("FCM batch finished with unconfirmed results: fcmMessageId={}, unknown={}", fcmMessageId, batchUnknown);
            }

            fcmMetrics.recordBatch(type != null ? type.name() : "UNKNOWN", batchTokens.size(), batchSuccess, batchFailure, batchUnknown, System.nanoTime() - startNanos);

            successCount += batchSuccess;
            failureCount += batchFailure;
            unknownCount += batchUnknown;

            if (fcmMessageId != null) {
                fcmTransactionService.updateIncrementalResult(fcmMessageId, batchSuccess, batchFailure);
            }
        }

        if (fcmMessageId != null) {
            fcmFailedTargetService.replaceFailedTargets(
                    fcmMessageId, undeliveredMemberIds(tokenAndMemberId, deliveredMemberIds));
        }

        return new DeliveryResult(successCount, failureCount, unknownCount);
    }

    /**
     * 실패했던 회원들에게만 다시 발송한다.
     *
     * <p>{@link #sendToMembers}와 달리 알림함 행({@code member_fcm_message})을 새로 만들지 않는다.
     * 최초 발송 때 이미 만들어져 있고, 재시도는 새 알림이 아니라 같은 알림의 재전송이기 때문이다.
     * 사용자 알림함에 같은 항목이 두 번 뜨지 않는 이유가 이것이다.
     *
     * <p>집계는 덮어쓰지 않고 이전 성공분 위에 합산한다. 자세한 규칙은
     * {@link kr.inuappcenterportal.inuportal.domain.firebase.model.FcmMessage#applyRetryResult}를 참고.
     */
    public void retryFailedTargets(Long fcmMessageId, Map<String, Long> tokenAndMemberId, String title, String body,
                                   FcmMessageType type, Long targetId, String path, int previousSendCount) {
        try {
            DeliveryResult result = dispatchToMembersInternal(
                    fcmMessageId, tokenAndMemberId, title, body, type, targetId, path);

            fcmTransactionService.applyRetryResult(
                    fcmMessageId, previousSendCount, result.successCount(), result.failureCount());

            log.warn("Admin notification retry finished: fcmMessageId={}, retried={}, success={}, failure={}, unknown={}",
                    fcmMessageId, tokenAndMemberId.size(), result.successCount(), result.failureCount(), result.unknownCount());
        } catch (Exception e) {
            // 재시도가 통째로 실패해도 이전 성공분은 살아 있어야 한다. markFailed는 sendCount를
            // 0으로 밀어버리므로 쓰지 않고, 재시도 대상 전부가 실패한 것으로만 확정한다.
            log.error("Admin notification retry failed: fcmMessageId={}, target={}, message={}",
                    fcmMessageId, tokenAndMemberId.size(), e.getMessage(), e);
            fcmTransactionService.applyRetryResult(fcmMessageId, previousSendCount, 0, tokenAndMemberId.size());
        }
    }

    /**
     * 이번 발송에서 <b>단 하나의 토큰도 전달되지 않은</b> 회원을 추린다. 재시도 대상이 된다.
     *
     * <p>결과를 확인하지 못한(미확인) 토큰도 성공으로 치지 않으므로 여기에 포함된다. 알림을 조용히
     * 유실시키는 쪽이 중복 수신보다 나쁘다는 기존 판단({@link #isRetryable})과 같은 방향이다.
     * 다만 재시도는 관리자가 명시적으로 누를 때만 일어나므로, 이 판단이 자동 재발송으로 번지지는 않는다.
     *
     * <p>회원과 연결되지 않은 토큰(로그아웃 기기 등, memberId가 없거나 음수)은 재시도 대상에서
     * 제외한다. 재시도는 회원의 현재 토큰을 다시 조회하는 방식이라 주인이 없으면 대상을 특정할 수 없다.
     */
    private Set<Long> undeliveredMemberIds(Map<String, Long> tokenAndMemberId, Set<Long> deliveredMemberIds) {
        Set<Long> undelivered = new HashSet<>();
        for (Long memberId : tokenAndMemberId.values()) {
            if (memberId != null && memberId > 0 && !deliveredMemberIds.contains(memberId)) {
                undelivered.add(memberId);
            }
        }
        return undelivered;
    }

    /**
     * 재시도 대기 시간(지수 백오프 + 지터).
     *
     * <p>지터를 빼면 한 청크에서 동시에 실패한 토큰들이 정확히 같은 시점에 재시도로 몰린다.
     * 2026-09-07 장애에서 재시도가 1회차와 똑같이 전멸한 이유가 이것이다.
     */
    private long backoffMillis(int attempt) {
        long exponential = BACKOFF_BASE_MILLIS * (1L << (attempt - 1));
        return exponential + ThreadLocalRandom.current().nextInt(BACKOFF_JITTER_MILLIS);
    }

    /**
     * 재시도해도 결과가 달라질 수 있는 오류인지 판단한다.
     * 토큰 자체가 무효한 경우(UNREGISTERED 등)는 재시도해도 동일하므로 즉시 실패로 확정한다.
     * 사유를 알 수 없는 경우(소켓 타임아웃처럼 MessagingErrorCode가 비어 있는 경우)는
     * 일시 장애로 보고 재시도한다. 영구 실패로 단정해 유실시키는 쪽이 더 나쁘다.
     *
     * <p>예외 메시지 문자열로 무효 토큰을 추가 판별하지 않는다. 2026-09-07 장애 로그 6,648건을
     * 전수 분류한 결과 무효 토큰(NotRegistered, APNs device token is disabled)은 <b>전부</b>
     * {@code MessagingErrorCode.UNREGISTERED}가 채워진 채로 왔고 아래 switch에서 이미 걸러진다.
     * 반대로 {@code errorCode}가 비어 있던 6,500건은 <b>전부</b> 타임아웃이었다. 즉 문자열 매칭은
     * 실제로 걸러낼 대상이 없으면서, "disabled"/"invalid" 같은 흔한 단어가 섞인 일시 장애를
     * 영구 실패로 오분류할 위험만 만든다.
     */
    private boolean isRetryable(FirebaseMessagingException exception) {
        if (exception == null) {
            return true;
        }
        MessagingErrorCode errorCode = exception.getMessagingErrorCode();
        if (errorCode == null) {
            return true;
        }
        return switch (errorCode) {
            case UNAVAILABLE, INTERNAL, QUOTA_EXCEEDED -> true;
            default -> false;
        };
    }

    private String describe(FirebaseMessagingException exception) {
        if (exception == null) {
            return "unknown";
        }
        return exception.getMessagingErrorCode() + " / " + exception.getMessage();
    }

    /**
     * DB에 이력을 남기지 않고 여러 사용자에게 알림을 보냅니다.
     *
     * @param memberIds 대상 사용자 ID 목록
     * @param title     알림 제목
     * @param body      알림 내용
     */
    @Transactional(readOnly = true)
    public void sendUntrackedNotification(List<Long> memberIds, String title, String body) {
        if (memberIds == null || memberIds.isEmpty()) {
            return;
        }
        List<FcmToken> tokens = fcmTokenRepository.findFcmTokensByMemberIds(memberIds);
        if (tokens.isEmpty()) {
            return;
        }

        Map<String, Long> tokenAndMemberId = tokens.stream()
                .collect(Collectors.toMap(
                        FcmToken::getToken,
                        FcmToken::getMemberId,
                        (existing, replacement) -> existing,
                        LinkedHashMap::new
                ));

        DeliveryResult deliveryResult = dispatchToMembersInternal(null, tokenAndMemberId, title, body, null, null);
        log.info("Untracked notification sent: targets={}, success={}, failure={}, unknown={}",
                tokenAndMemberId.size(), deliveryResult.successCount(), deliveryResult.failureCount(), deliveryResult.unknownCount());
    }

    /**
     * DB에 이력을 남기면서(알림함 노출) 푸시 알림을 보냅니다.
     */
    @Transactional
    public TrackedNotificationDispatch prepareTrackedNotification(List<Long> memberIds, String title, String body, FcmMessageType type, Long targetId) {
        return prepareTrackedNotification(memberIds, title, body, type, targetId, null);
    }

    @Transactional
    public TrackedNotificationDispatch prepareTrackedNotification(List<Long> memberIds, String title, String body, FcmMessageType type, Long targetId, String path) {
        if (memberIds == null || memberIds.isEmpty()) {
            return null;
        }

        List<FcmToken> fcmTokens = fcmTokenRepository.findFcmTokensByMemberIds(memberIds);
        Map<String, Long> tokenAndMemberId = fcmTokens.stream()
                .collect(Collectors.toMap(
                        FcmToken::getToken,
                        fcmToken -> fcmToken.getMemberId() == null ? UNLINKED_MEMBER_ID : fcmToken.getMemberId(),
                        (existing, replacement) -> existing,
                        LinkedHashMap::new
                ));

        FcmMessage fcmMessage = saveTrackedMessage(title, body, false, tokenAndMemberId.size(), targetId, path);
        batchInsertMemberFcmMessages(fcmMessage.getId(), memberIds, type);

        TrackedNotificationDispatch dispatch =
                new TrackedNotificationDispatch(fcmMessage.getId(), tokenAndMemberId, title, body, type, targetId, path);

        // 저장 트랜잭션이 커밋된 뒤에 FcmEventListener가 발송한다.
        // 호출한 도메인 트랜잭션이 롤백되면 알림함 행과 함께 발송도 취소된다.
        // 호출부(ReplyService, FcmAsyncService)는 더 이상 dispatchTrackedNotification을
        // 직접 호출하면 안 된다 — 이 이벤트가 대신 트리거한다.
        eventPublisher.publishEvent(new TrackedNotificationDispatchEvent(dispatch));

        return dispatch;
    }

    public void dispatchTrackedNotification(TrackedNotificationDispatch dispatch) {
        if (dispatch == null) {
            return;
        }
        // 발송 시작 시 PENDING → PROCESSING으로 전이한다. 이 전이가 없으면 대량 배치가
        // 나가는 동안에도 행이 계속 PENDING으로 보여, 유실 보정 스케줄러의 원자적 lease가
        // 정상적으로 발송 중인 행을 가로채 중복 발송시킬 수 있다 (#431).
        fcmTransactionService.updateStatusToProcessing(dispatch.fcmMessageId());
        if (!dispatch.tokenAndMemberId().isEmpty()) {
            DeliveryResult deliveryResult = dispatchToMembersInternal(dispatch.fcmMessageId(), dispatch.tokenAndMemberId(), dispatch.title(), dispatch.body(), dispatch.type(), dispatch.targetId(), dispatch.path());
            fcmTransactionService.updateFinalStatus(dispatch.fcmMessageId(), deliveryResult.successCount(), deliveryResult.failureCount());
        } else {
            fcmTransactionService.updateFinalStatus(dispatch.fcmMessageId(), 0, 0);
        }
    }


    @Transactional(readOnly = true)
    public List<AdminNotificationResponse> countAdminFcmMessagesSuccess(int page) {
        Pageable pageable = PageRequest.of(page - 1, 8, Sort.by(Sort.Direction.DESC, "id"));
        Page<FcmMessage> fcmMessages = fcmMessageRepository.findAllByAdminMessageTrue(pageable);

        List<Long> ids = fcmMessages.stream().map(FcmMessage::getId).toList();
        Map<Long, Integer> retryableCounts = countRetryableTargets(ids);
        Map<Long, NotificationReadStats> readStats = notificationReadStatsReader.findAll(ids);

        return fcmMessages.stream()
                .map(message -> AdminNotificationResponse.of(
                        message,
                        retryableCounts.getOrDefault(message.getId(), 0),
                        readStats.getOrDefault(message.getId(), NotificationReadStats.empty())))
                .toList();
    }

    @Transactional(readOnly = true)
    public AdminNotificationResponse findAdminNotificationResult(Long fcmMessageId) {
        FcmMessage fcmMessage = fcmMessageRepository.findByIdAndAdminMessageTrue(fcmMessageId)
                .orElseThrow(() -> new MyException(MyErrorCode.MESSAGE_NOT_FOUND));
        return AdminNotificationResponse.of(
                fcmMessage,
                fcmMessageFailedTargetRepository.countByFcmMessageId(fcmMessageId),
                notificationReadStatsReader.findOne(fcmMessageId));
    }


    private Map<Long, Integer> countRetryableTargets(List<Long> fcmMessageIds) {
        if (fcmMessageIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, Integer> counts = new LinkedHashMap<>();
        for (Object[] row : fcmMessageFailedTargetRepository.countGroupedByFcmMessageIds(fcmMessageIds)) {
            counts.put((Long) row[0], ((Number) row[1]).intValue());
        }
        return counts;
    }

    @Transactional(readOnly = true)
    public ListResponseDto<NotificationResponse> findNotifications(Member member, int page) {
        int pageIndex = page > 0 ? page - 1 : page;

        Pageable pageable = PageRequest.of(pageIndex, 10, Sort.by(Sort.Direction.DESC, "id"));
        Page<MemberFcmMessage> messages = memberFcmMessageRepository.findAllByMemberId(member.getId(), pageable);

        Map<Long, FcmMessage> fcmMessageMap = fcmMessageRepository.findAllById(
                        messages.stream().map(MemberFcmMessage::getFcmMessageId).toList()
                ).stream()
                .collect(Collectors.toMap(FcmMessage::getId, message -> message, (existing, replacement) -> existing));

        List<NotificationResponse> notificationResponses = messages.stream().map(message -> {
            FcmMessage fcmMessage = fcmMessageMap.get(message.getFcmMessageId());
            if (fcmMessage == null) {
                throw new MyException(MyErrorCode.MESSAGE_NOT_FOUND);
            }
            return NotificationResponse.from(message, fcmMessage);
        }).toList();

        return ListResponseDto.of(messages.getTotalPages(), messages.getTotalElements(), notificationResponses);
    }

    @Transactional
    public void markNotificationAsRead(Member member, Long memberFcmMessageId) {
        if (member == null || memberFcmMessageId == null) {
            return;
        }
        MemberFcmMessage message = memberFcmMessageRepository.findByIdAndMemberId(memberFcmMessageId, member.getId())
                .orElseThrow(() -> new MyException(MyErrorCode.MESSAGE_NOT_FOUND));
        message.markAsRead(NotificationReadSource.INBOX);
    }

    /**
     * 푸시 payload의 공통 식별자로 읽음 처리하는 메서드.
     * <p>
     * 푸시 payload에는 수신자 전체가 공유하는 fcmMessageId만 실린다. 개인 알림함 행은
     * 인증된 회원 정보와 조합해 서버가 특정한다.
     */
    @Transactional
    public void markNotificationAsReadByFcmMessageId(Member member, Long fcmMessageId) {
        if (member == null || fcmMessageId == null) {
            return;
        }
        List<MemberFcmMessage> messages =
                memberFcmMessageRepository.findAllByFcmMessageIdAndMemberId(fcmMessageId, member.getId());

        if (messages.isEmpty()) {
            throw new MyException(MyErrorCode.MESSAGE_NOT_FOUND);
        }
        messages.forEach(message -> message.markAsRead(NotificationReadSource.PUSH));
    }

    /**
     * 해당 페이지 전체 읽음 처리 메서드
     */
    @Transactional
    public void markPageNotificationAsRead(Member member, int page) {
        if (member == null) {
            return;
        }
        Pageable pageable = PageRequest.of(page > 0 ? --page : page, 10, Sort.by(Sort.Direction.DESC, "id"));
        memberFcmMessageRepository.findAllByMemberId(member.getId(), pageable)
                .forEach(message -> message.markAsRead(NotificationReadSource.BULK));
    }

    /**
     * 전체 읽음 처리 메서드
     */
    @Transactional
    public int markAllNotificationAsRead(Member member) {
        if (member == null) {
            return 0;
        }

        return memberFcmMessageRepository.markAllAsReadByMemberId(member.getId(), LocalDateTime.now());
    }

    /**
     * 읽지 않은 알림 갯수 조회 메서드
     */
    public int findIsReadFalseNotification(Member member) {
        if (member == null) {
            return 0;
        }

        return memberFcmMessageRepository.countByMemberIdAndIsReadFalse(member.getId());
    }

    @Transactional(readOnly = true)
    public boolean hasUnreadNotification(Member member) {
        if (member == null) {
            return false;
        }
        return memberFcmMessageRepository.existsByMemberIdAndIsReadFalseAndViewCountLessThan(member.getId(), NotificationViewService.AUTO_READ_VIEW_THRESHOLD); // 2
    }

    private MulticastMessage createMulticastMessage(List<String> tokens, String title, String body, FcmMessageType type, Long targetId, String path) {
        return createMulticastMessage(tokens, title, body, type, targetId, path, null);
    }

    private MulticastMessage createMulticastMessage(List<String> tokens, String title, String body, FcmMessageType type, Long targetId, String path, Long fcmMessageId) {
        // notification(title, body)과 data를 항상 함께 발송한다 (data-only 발송 금지)
        // Android 백그라운드 노출 및 포그라운드 배너 표시를 위해 두 블록이 모두 필요하다
        MulticastMessage.Builder builder = MulticastMessage.builder()
                .addAllTokens(tokens)
                .setNotification(Notification.builder()
                        .setTitle(title)
                        .setBody(body)
                        .build());

        if (type != null) {
            builder.putData("type", type.name());
        }
        if (targetId != null) {
            builder.putData("targetId", String.valueOf(targetId));

            // 공지사항인 경우 noticeId로도 탑재해 주어 클라이언트 편의 제공
            if (type == FcmMessageType.SCHOOL_NOTICE || type == FcmMessageType.DEPARTMENT) {
                builder.putData("noticeId", String.valueOf(targetId));
            }
        }
        // 라우팅 정보는 클라이언트가 data 블록에서만 판단하므로 notification에는 넣지 않는다
        if (path != null && !path.isBlank()) {
            builder.putData("path", path);
        }
        // 수신자 전체가 공유하는 알림 식별자. 클라이언트는 이 값으로 읽음 처리 API를 호출하고,
        // 서버가 인증된 회원 정보와 조합해 개인 알림함 행을 특정한다.
        if (fcmMessageId != null) {
            builder.putData("fcmMessageId", String.valueOf(fcmMessageId));
        }
        return builder.build();
    }

    /**
     * 채팅 알림을 위한 특화된 푸시 발송 메서드 (OS별 그룹화 및 무음 처리 지원)
     */
    @Transactional(readOnly = true)
    public void sendChatNotification(List<Long> memberIds, String title, String body, Long chatRoomId, boolean isMuted) {
        ChatPushPayload payload = ChatPushPayload.builder()
                .title(title)
                .body(body)
                .senderName(title)
                .rawMessage(body)
                .chatRoomId(chatRoomId)
                .isGroup(false)
                .isMuted(isMuted)
                .sentAt(System.currentTimeMillis())
                .badgeCount(null)
                .build();
        sendChatNotification(memberIds, payload);
    }

    @Transactional(readOnly = true)
    public void sendChatNotification(List<Long> memberIds, ChatPushPayload payload) {
        if (memberIds == null || memberIds.isEmpty()) {
            return;
        }
        List<FcmToken> tokens = fcmTokenRepository.findFcmTokensByMemberIds(memberIds);
        if (tokens.isEmpty()) {
            return;
        }

        List<String> tokenStrings = tokens.stream().map(FcmToken::getToken).toList();
        for (List<String> batchTokens : fcmDispatchGate.chunk(tokenStrings)) {
            MulticastMessage message = createChatMessage(batchTokens, payload);
            long startNanos = System.nanoTime();
            int batchSuccess = 0;
            int batchFailure = 0;
            try {
                BatchResponse response = fcmDispatchGate.send(message);
                batchSuccess = response.getSuccessCount();
                batchFailure = response.getFailureCount();
                log.info("Chat push sent: room={}, isMuted={}, isGroup={}, badge={}, targets={}, success={}, failure={}",
                        payload.chatRoomId(), payload.isMuted(), payload.isGroup(), payload.badgeCount(),
                        batchTokens.size(), batchSuccess, batchFailure);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                batchFailure = batchTokens.size();
                log.warn("Chat push interrupted: room={}, undelivered={}", payload.chatRoomId(), batchTokens.size());
                fcmMetrics.recordBatch("CHAT", batchTokens.size(), 0, batchFailure, System.nanoTime() - startNanos);
                break;
            } catch (Exception e) {
                batchFailure = batchTokens.size();
                log.error("Chat push failed: room={}, isMuted={}, targets={}, error={}",
                        payload.chatRoomId(), payload.isMuted(), batchTokens.size(), e.getMessage(), e);
            }
            fcmMetrics.recordBatch("CHAT", batchTokens.size(), batchSuccess, batchFailure, System.nanoTime() - startNanos);
        }
    }

    /**
     * 채팅 메시지는 다른 알림과 달리 플랫폼별로 페이로드 형태를 다르게 보낸다.
     *
     * <p>Android: <b>data-only</b>. notification 블록이 있으면 OS가 알림을 직접 그려
     * 버리고 앱의 백그라운드 메시지 핸들러가 실행되지 않는다. 그러면 앱이 채팅방
     * 단위로 알림을 묶는(MessagingStyle / group) 코드를 돌릴 기회 자체가 없다.
     * 제목/본문/채널 선택에 필요한 값은 전부 data로 내려보내고, 실제 노출은 앱이
     * 한다. data-only가 backgrounded 상태에서도 지연 없이 배달되도록 priority는 HIGH.
     *
     * <p>iOS: 반대로 앱이 손댈 수 있는 게 없다. 백그라운드/종료 상태의 알림은 APNs가
     * aps 블록 그대로 그리므로 스레드 묶음은 서버가 넣는 {@code thread-id}, 무음 알림은
     * {@code interruption-level: passive}와 {@code apns-priority: 5}, 앱 아이콘 배지는
     * {@code badge}로 제어한다.
     *
     * <p>따라서 모든 플랫폼에 함께 나가는 최상위 {@code setNotification}은 쓰지 않는다.
     */
    MulticastMessage createChatMessage(List<String> tokens, ChatPushPayload payload) {
        String roomIdStr = String.valueOf(payload.chatRoomId());
        String senderName = payload.senderName() != null ? payload.senderName() : payload.title();
        String rawMessage = payload.rawMessage() != null ? payload.rawMessage() : payload.body();

        Aps.Builder apsBuilder = Aps.builder()
                // 앱의 포그라운드 표시 경로도 chatRoomId를 그대로 threadId로 쓴다.
                .setThreadId(roomIdStr)
                .setAlert(ApsAlert.builder()
                        .setTitle(payload.title())
                        .setBody(payload.body())
                        .build());

        if (payload.badgeCount() != null) {
            apsBuilder.setBadge(Math.max(0, payload.badgeCount()));
        }

        if (payload.isMuted()) {
            apsBuilder.putCustomData("interruption-level", "passive");
        } else {
            apsBuilder.setSound("default");
        }

        return MulticastMessage.builder()
                .addAllTokens(tokens)
                // 웹뷰에서 라우팅할 때 참조할 공통 데이터 페이로드
                .putData("type", "CHAT")
                .putData("chatRoomId", roomIdStr)
                // Android는 notification 블록이 없으므로 표시용 문구도 data로 내려준다
                .putData("chatRoomName", payload.title())
                .putData("messageText", payload.body())
                // MessagingStyle 확장 필드 (구버전 앱은 무시, 신버전 앱이 우선 사용)
                .putData("senderName", senderName)
                .putData("rawMessage", rawMessage)
                .putData("isGroup", String.valueOf(payload.isGroup()))
                .putData("sentAt", String.valueOf(payload.sentAt()))
                // 채널(소리/무음) 선택은 앱이 이 값으로 판단한다
                .putData("muted", String.valueOf(payload.isMuted()))
                // 라우팅 정보는 data 블록에만 포함 (채팅방은 path param 형태)
                .putData("path", "/chat/" + roomIdStr)
                .setAndroidConfig(AndroidConfig.builder()
                        .setPriority(AndroidConfig.Priority.HIGH)
                        .build())
                .setApnsConfig(ApnsConfig.builder()
                        .putHeader("apns-push-type", "alert")
                        .putHeader("apns-priority", payload.isMuted() ? "5" : "10")
                        .setAps(apsBuilder.build())
                        .build())
                .build();
    }


    private FcmMessage saveTrackedMessage(String title, String body, boolean adminMessage, int targetCount, Long targetId) {
        return saveTrackedMessage(title, body, adminMessage, targetCount, targetId, null);
    }

    private FcmMessage saveTrackedMessage(String title, String body, boolean adminMessage, int targetCount, Long targetId, String path) {
        FcmMessage fcmMessage = FcmMessage.builder()
                .title(title)
                .body(body)
                .isAdminMessage(adminMessage)
                .targetId(targetId)
                .path(path)
                .build();
        fcmMessage.markPending(targetCount);
        return fcmMessageRepository.saveAndFlush(fcmMessage);
    }

    private NotificationTargets getAdminNotificationTargets(AdminNotificationRequest request) {
        AdminNotificationTargetType targetType = request.resolveTargetType();
        AdminNotificationSubFilter subFilter = request.resolveSubFilter();

        List<Long> targetMemberIds = switch (targetType) {
            case ALL -> memberRepository.findAllIds();
            case LOGGED_IN -> memberRepository.findIdsWithLinkedFcmToken();
            case LOGGED_OUT -> memberRepository.findIdsWithoutLinkedFcmToken();
            case MEMBERS -> getExistingMemberIds(request.memberIds());
            case STUDENT_IDS -> getStudentIdTargetMemberIds(request.studentIds());
            case DEPARTMENTS -> getDepartmentTargetMemberIds(request.departments());
        };

        if (subFilter != AdminNotificationSubFilter.NONE) {
            List<Long> subFilterMemberIds = getSubFilterTargetMemberIds(subFilter);
            java.util.Set<Long> subFilterSet = new java.util.HashSet<>(subFilterMemberIds);
            targetMemberIds = targetMemberIds.stream()
                    .filter(subFilterSet::contains)
                    .toList();
        }

        List<Long> finalMemberIds = distinctMemberIds(targetMemberIds);

        List<FcmToken> fcmTokens;
        if (subFilter != AdminNotificationSubFilter.NONE) {
            if (targetType == AdminNotificationTargetType.LOGGED_OUT) {
                fcmTokens = List.of();
            } else if (finalMemberIds.isEmpty()) {
                fcmTokens = List.of();
            } else {
                fcmTokens = fcmTokenRepository.findFcmTokensByMemberIds(finalMemberIds);
            }
        } else {
            fcmTokens = switch (targetType) {
                case ALL -> fcmTokenRepository.findAllTokens();
                case LOGGED_IN -> fcmTokenRepository.findAllByMemberIdIsNotNull();
                case LOGGED_OUT -> fcmTokenRepository.findAllByMemberIdIsNull();
                case MEMBERS -> getMemberTargetTokens(request.memberIds());
                case STUDENT_IDS -> getStudentIdTargetTokens(request.studentIds());
                case DEPARTMENTS -> getDepartmentTargetTokens(request.departments());
            };
        }

        Map<String, Long> tokenAndMemberId = fcmTokens.stream()
                .collect(Collectors.toMap(
                        FcmToken::getToken,
                        fcmToken -> fcmToken.getMemberId() == null ? UNLINKED_MEMBER_ID : fcmToken.getMemberId(),
                        (existing, replacement) -> existing,
                        LinkedHashMap::new
                ));

        return new NotificationTargets(
                tokenAndMemberId,
                finalMemberIds
        );
    }

    private List<Long> getSubFilterTargetMemberIds(AdminNotificationSubFilter subFilter) {
        if (subFilter == null || subFilter == AdminNotificationSubFilter.NONE) {
            return memberRepository.findAllIds();
        }

        java.util.Optional<Semester> activeSemesterOpt = semesterService.resolveCurrentSemester();
        Long activeSemesterId = activeSemesterOpt.map(Semester::getId).orElse(null);

        return switch (subFilter) {
            case NONE -> memberRepository.findAllIds();

            case NO_TIMETABLE_CURRENT_SEMESTER -> {
                if (activeSemesterId == null) yield List.of();
                yield memberRepository.findIdsWithoutTimeTableForSemester(activeSemesterId);
            }

            case EMPTY_TIMETABLE -> {
                if (activeSemesterId == null) yield List.of();
                yield memberRepository.findIdsWithEmptyTimeTableForSemester(activeSemesterId);
            }

            case PAST_USER_NO_CURRENT_TIMETABLE -> {
                if (activeSemesterId == null) yield List.of();
                List<Semester> semesters = semesterRepository.findAllByOrderByStartDateDesc();
                Long pastSemesterId = null;
                for (int i = 0; i < semesters.size(); i++) {
                    if (semesters.get(i).getId().equals(activeSemesterId) && i + 1 < semesters.size()) {
                        pastSemesterId = semesters.get(i + 1).getId();
                        break;
                    }
                }
                if (pastSemesterId == null) yield List.of();
                yield memberRepository.findIdsWithPastTimeTableButNoCurrentSemester(activeSemesterId, pastSemesterId);
            }

            case NO_FRIENDS -> memberRepository.findIdsWithNoFriends();

            case NO_COMMUNITY_ACTIVITY -> memberRepository.findIdsWithNoCommunityActivity();
        };
    }

    private List<FcmToken> getMemberTargetTokens(List<Long> memberIds) {
        if (memberIds == null || memberIds.isEmpty()) {
            return List.of();
        }
        return fcmTokenRepository.findFcmTokensByMemberIds(memberIds);
    }

    private List<Long> getExistingMemberIds(List<Long> memberIds) {
        if (memberIds == null || memberIds.isEmpty()) {
            return List.of();
        }

        return memberRepository.findAllById(memberIds).stream()
                .map(Member::getId)
                .toList();
    }

    private List<Long> getDepartmentTargetMemberIds(List<Department> departments) {
        if (departments == null || departments.isEmpty()) {
            return List.of();
        }
        return memberRepository.findIdsByDepartmentIn(departments);
    }

    private List<Long> getStudentIdTargetMemberIds(List<String> studentIds) {
        if (studentIds == null || studentIds.isEmpty()) {
            return List.of();
        }
        return memberRepository.findIdsByStudentIdIn(studentIds);
    }

    private List<FcmToken> getStudentIdTargetTokens(List<String> studentIds) {
        if (studentIds == null || studentIds.isEmpty()) {
            return List.of();
        }

        List<Long> memberIds = getStudentIdTargetMemberIds(studentIds);
        if (memberIds.isEmpty()) {
            return List.of();
        }

        return fcmTokenRepository.findFcmTokensByMemberIds(memberIds);
    }

    private List<FcmToken> getDepartmentTargetTokens(List<Department> departments) {
        if (departments == null || departments.isEmpty()) {
            return List.of();
        }

        List<Long> memberIds = getDepartmentTargetMemberIds(departments);
        if (memberIds.isEmpty()) {
            return List.of();
        }

        return fcmTokenRepository.findFcmTokensByMemberIds(memberIds);
    }

    private List<Long> distinctMemberIds(List<Long> memberIds) {
        if (memberIds == null || memberIds.isEmpty()) {
            return List.of();
        }

        return memberIds.stream()
                .filter(Objects::nonNull)
                .distinct()
                .toList();
    }

    /**
     * 회원 한 명에게 Daily Brief 류 알림을 보낸다. 트랜잭션 처리는 {@link #sendPreClassNotification}과 같다:
     * 발송(외부 HTTP)은 트랜잭션 밖에서 하고, 이력 생성과 결과 반영만 {@link FcmTransactionService}의
     * 짧은 REQUIRES_NEW 쓰기 트랜잭션으로 끝낸다. 호출자가 read-only 트랜잭션 안이어도 쓰기가 그 트랜잭션을
     * rollback-only로 오염시키지 않고, 사용자 한 명의 저장 실패가 다른 사용자에게 번지지 않는다.
     */
    public void sendDailyBriefNotification(Long memberId, String title, String body, FcmMessageType type, String path) {
        sendMemberNotification(memberId, title, body, type, path, null);
    }

    /**
     * 수업 시작 전 알림. {@link #sendDailyBriefNotification}과 같은 알림을 보내되, push-to-start 토큰이
     * 등록된 iOS 기기에는 일반 알림 대신 같은 제목/본문을 alert로 실은 Live Activity 시작 푸시를 보낸다.
     * 사용자에겐 알림 한 번과 함께 잠금화면/Dynamic Island에 수업 카운트다운이 뜬다.
     *
     * <p>Live Activity 발송이 실패한 기기는 일반 알림으로 대체해, 알림 자체는 잃지 않는다.
     *
     * <p>일부러 트랜잭션을 걸지 않는다. FCM 발송(기기마다 단건 + 멀티캐스트)은 외부 HTTP라 수 초까지 걸릴 수
     * 있어, 트랜잭션 안에 두면 그동안 DB 커넥션을 붙잡는다. 이력 생성과 결과 반영은 각각
     * {@link FcmTransactionService}의 짧은 REQUIRES_NEW 트랜잭션으로 끝낸다. 호출하는 스케줄러가 read-only
     * 트랜잭션이어도, 쓰기가 그 트랜잭션을 rollback-only로 오염시키지 않는다.
     */
    public Set<String> sendPreClassNotification(Long memberId, String title, String body, FcmMessageType type,
                                                String path, LiveActivityStartPush liveActivity) {
        return sendMemberNotification(memberId, title, body, type, path, liveActivity);
    }

    /**
     * @param liveActivity null이면 모든 기기에 일반 알림만 보낸다.
     * @return Live Activity 시작 푸시를 받은 기기의 FCM 토큰 (나머지는 일반 알림으로 받았다)
     */
    private Set<String> sendMemberNotification(Long memberId, String title, String body, FcmMessageType type,
                                               String path, LiveActivityStartPush liveActivity) {
        if (memberId == null) {
            return Set.of();
        }

        List<FcmToken> fcmTokens = fcmTokenRepository.findFcmTokensByMemberIds(List.of(memberId));
        Long fcmMessageId = fcmTransactionService.createMemberNotification(title, body, memberId, type);

        int success = 0;
        int failure = 0;
        Set<String> seen = new HashSet<>();
        Set<String> liveActivityTokens = new HashSet<>();
        List<String> notificationTokens = new ArrayList<>();
        for (FcmToken fcmToken : fcmTokens) {
            if (!seen.add(fcmToken.getToken())) {
                continue;
            }
            if (liveActivity != null && fcmToken.getLiveActivityStartToken() != null
                    && sendLiveActivityStart(fcmToken, title, body, liveActivity)) {
                success++;
                liveActivityTokens.add(fcmToken.getToken());
                continue;
            }
            notificationTokens.add(fcmToken.getToken());
        }

        if (!notificationTokens.isEmpty()) {
            MulticastMessage message = isOngoingCandidateType(type, liveActivity)
                    ? createOngoingMemberMessage(notificationTokens, title, body, type, path, fcmMessageId, liveActivity)
                    : createMulticastMessage(notificationTokens, title, body, type, null, path, fcmMessageId);
            try {
                BatchResponse response = fcmDispatchGate.send(message);
                success += response.getSuccessCount();
                failure += response.getFailureCount();
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                failure += notificationTokens.size();
                log.warn("Member push interrupted: type={}, memberId={}", type, memberId);
            } catch (Exception e) {
                failure += notificationTokens.size();
                log.error("Member push failed: type={}, memberId={}, error={}", type, memberId, e.getMessage(), e);
            }
        }

        fcmTransactionService.updateFinalStatus(fcmMessageId, success, failure);
        log.info("Member push sent: type={}, memberId={}, success={}, failure={}", type, memberId, success, failure);
        return liveActivityTokens;
    }

    private boolean isOngoingCandidateType(FcmMessageType type, LiveActivityStartPush liveActivity) {
        return type == FcmMessageType.DAILY_BRIEF_TIMETABLE && liveActivity != null;
    }

    /**
     * 시간표 수업 시작 전 알림({@link FcmMessageType#DAILY_BRIEF_TIMETABLE}) 등 실시간 Ongoing Activity로
     * 승격될 수 있는 회원 알림 메시지를 생성한다.
     *
     * <p>Android: <b>data-only (priority: HIGH)</b>. 최상위 notification 블록이 있으면 Android OS가
     * 알림 카드를 시스템 트레이에 먼저 그려 버려, 클라이언트의 Live Update / Now Bar와 함께 2개가 중복으로
     * 표시되는 문제가 발생한다. data-only로 발송하여 클라이언트 백그라운드 핸들러가 사용자 나우바 설정에 따라
     * 실시간 나우바로 승격하거나(중복 없음) 일반 알림으로 표시하도록 제어권을 넘긴다.
     *
     * <p>iOS: push-to-start 토큰이 없는 기기이거나 Live Activity 발송에 실패한 폴백 대상이므로,
     * APNs alert와 sound를 aps 블록에 실어 일반 알림 센터에 정상 노출되도록 한다.
     */
    private MulticastMessage createOngoingMemberMessage(List<String> tokens, String title, String body, FcmMessageType type, String path, Long fcmMessageId, LiveActivityStartPush liveActivity) {
        Aps.Builder apsBuilder = Aps.builder()
                .setAlert(ApsAlert.builder()
                        .setTitle(title)
                        .setBody(body)
                        .build())
                .setSound("default");

        MulticastMessage.Builder builder = MulticastMessage.builder()
                .addAllTokens(tokens)
                .putData("type", type != null ? type.name() : "")
                .putData("title", title)
                .putData("body", body)
                .setAndroidConfig(AndroidConfig.builder()
                        .setPriority(AndroidConfig.Priority.HIGH)
                        .build())
                .setApnsConfig(ApnsConfig.builder()
                        .putHeader("apns-priority", "10")
                        .setAps(apsBuilder.build())
                        .build());

        if (liveActivity != null && liveActivity.propsJson() != null) {
            builder.putData("liveProps", liveActivity.propsJson());
        }
        if (path != null && !path.isBlank()) {
            builder.putData("path", path);
        }
        if (fcmMessageId != null) {
            builder.putData("fcmMessageId", String.valueOf(fcmMessageId));
        }
        return builder.build();
    }

    private boolean sendLiveActivityStart(FcmToken fcmToken, String title, String body, LiveActivityStartPush liveActivity) {
        try {
            fcmDispatchGate.sendOne(createLiveActivityStartMessage(
                    fcmToken.getToken(), fcmToken.getLiveActivityStartToken(), title, body, liveActivity,
                    Instant.now().getEpochSecond()));
            return true;
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            return false;
        } catch (Exception e) {
            log.warn("Live Activity push-to-start failed, falling back to notification: fcmTokenId={}, error={}",
                    fcmToken.getId(), e.getMessage());
            return false;
        }
    }

    /**
     * 떠 있는 Live Activity를 갱신({@code update})하거나 끝낸다({@code end}). 기기 FCM 토큰과 그 Activity의
     * 업데이트 push 토큰으로 보낸다. 실패하면 예외를 그대로 던진다 — 재시도 여부는 호출자가 정한다.
     *
     * @param staleDateSec     update일 때 이 시각 이후 내용이 낡은 것으로 표시된다. null이면 싣지 않는다.
     * @param dismissalDateSec end일 때 잠금화면에서 이 시각에 사라진다. null이면 시스템 기본(최대 4시간).
     */
    public void sendLiveActivityEvent(String fcmToken, String activityPushToken, String event, String propsJson,
                                      Long staleDateSec, Long dismissalDateSec) throws Exception {
        fcmDispatchGate.sendOne(createLiveActivityEventMessage(fcmToken, activityPushToken, event,
                LiveActivityStartPush.TIMETABLE_ACTIVITY_NAME, propsJson, staleDateSec, dismissalDateSec,
                Instant.now().getEpochSecond()));
    }

    /**
     * ActivityKit update/end 규격. alert는 싣지 않는다(조용히 갱신·종료).
     */
    static Message createLiveActivityEventMessage(String fcmToken, String activityPushToken, String event,
                                                  String activityName, String propsJson, Long staleDateSec,
                                                  Long dismissalDateSec, long nowEpochSec) {
        Map<String, Object> contentState = new LinkedHashMap<>();
        contentState.put("name", activityName);
        contentState.put("props", propsJson);

        Aps.Builder aps = Aps.builder()
                .putCustomData("event", event)
                .putCustomData("timestamp", nowEpochSec)
                .putCustomData("content-state", contentState);
        if (staleDateSec != null) {
            aps.putCustomData("stale-date", staleDateSec);
        }
        if (dismissalDateSec != null) {
            aps.putCustomData("dismissal-date", dismissalDateSec);
        }

        return Message.builder()
                .setToken(fcmToken)
                .setApnsConfig(ApnsConfig.builder()
                        .setLiveActivityToken(activityPushToken)
                        .putHeader("apns-priority", "10")
                        .setAps(aps.build())
                        .build())
                .build();
    }

    /**
     * FCM HTTP v1의 Live Activity 발송 형식. {@code apns.live_activity_token}을 실으면 FCM이
     * apns-push-type(liveactivity)과 토픽({bundleId}.push-type.liveactivity)을 맞춰 APNs로 보낸다.
     * aps 본문은 ActivityKit push-to-start 규격이다: event=start에는 attributes-type/attributes와
     * alert가 필수다.
     */
    static Message createLiveActivityStartMessage(String fcmToken, String liveActivityToken, String title, String body,
                                                  LiveActivityStartPush liveActivity, long nowEpochSec) {
        Map<String, Object> contentState = new LinkedHashMap<>();
        contentState.put("name", liveActivity.activityName());
        contentState.put("props", liveActivity.propsJson());

        Aps aps = Aps.builder()
                .setAlert(ApsAlert.builder().setTitle(title).setBody(body).build())
                .setSound("default")
                .putCustomData("event", "start")
                .putCustomData("timestamp", nowEpochSec)
                .putCustomData("attributes-type", LiveActivityStartPush.ATTRIBUTES_TYPE)
                .putCustomData("attributes", Map.of())
                .putCustomData("content-state", contentState)
                .putCustomData("stale-date", liveActivity.staleDateSec())
                .build();

        return Message.builder()
                .setToken(fcmToken)
                .setApnsConfig(ApnsConfig.builder()
                        .setLiveActivityToken(liveActivityToken)
                        .putHeader("apns-priority", "10")
                        .putHeader("apns-expiration", String.valueOf(liveActivity.expirationSec()))
                        .setAps(aps)
                        .build())
                .build();
    }

    private record DeliveryResult(
            int successCount,
            int failureCount,
            /** 호출이 타임아웃되어 토큰별 성공 여부를 확인하지 못한 건수. 실패로 집계하지 않는다. */
            int unknownCount
    ) {
    }

    private record NotificationTargets(
            Map<String, Long> tokenAndMemberId,
            List<Long> targetMemberIds
    ) {
    }
}
