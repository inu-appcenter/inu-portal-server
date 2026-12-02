package kr.inuappcenterportal.inuportal.domain.schedulePoll.service;

import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatMemberStatus;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatRoomMemberRepository;
import kr.inuappcenterportal.inuportal.domain.member.model.Member;
import kr.inuappcenterportal.inuportal.domain.member.repository.BlockRepository;
import kr.inuappcenterportal.inuportal.domain.schedulePoll.dto.request.SchedulePollCreateRequestDto;
import kr.inuappcenterportal.inuportal.domain.schedulePoll.dto.request.SchedulePollUpdateRequestDto;
import kr.inuappcenterportal.inuportal.domain.schedulePoll.dto.response.SchedulePollCreateResponseDto;
import kr.inuappcenterportal.inuportal.domain.schedulePoll.dto.response.SchedulePollDetailResponseDto;
import kr.inuappcenterportal.inuportal.domain.schedulePoll.dto.response.SchedulePollJoinPreviewResponseDto;
import kr.inuappcenterportal.inuportal.domain.schedulePoll.dto.response.SchedulePollMyListItemResponseDto;
import kr.inuappcenterportal.inuportal.domain.schedulePoll.dto.response.SchedulePollResultResponseDto;
import kr.inuappcenterportal.inuportal.domain.schedulePoll.dto.response.SchedulePollRevisionResponseDto;
import kr.inuappcenterportal.inuportal.domain.schedulePoll.enums.DurationMode;
import kr.inuappcenterportal.inuportal.domain.schedulePoll.enums.JoinBlockReason;
import kr.inuappcenterportal.inuportal.domain.schedulePoll.enums.MyPollFilter;
import kr.inuappcenterportal.inuportal.domain.schedulePoll.enums.ParticipantStatus;
import kr.inuappcenterportal.inuportal.domain.schedulePoll.enums.PollDay;
import kr.inuappcenterportal.inuportal.domain.schedulePoll.enums.SchedulePollStatus;
import kr.inuappcenterportal.inuportal.domain.schedulePoll.exception.SchedulePollErrorCode;
import kr.inuappcenterportal.inuportal.domain.schedulePoll.exception.SchedulePollException;
import kr.inuappcenterportal.inuportal.domain.schedulePoll.model.SchedulePoll;
import kr.inuappcenterportal.inuportal.domain.schedulePoll.model.SchedulePollResult;
import kr.inuappcenterportal.inuportal.domain.schedulePoll.repository.SchedulePollRepository;
import kr.inuappcenterportal.inuportal.domain.schedulePoll.repository.SchedulePollResultRepository;
import kr.inuappcenterportal.inuportal.domain.schedulePoll.repository.SchedulePollSubmissionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import static kr.inuappcenterportal.inuportal.domain.schedulePoll.service.SchedulePollDisplayUtils.columns;
import static kr.inuappcenterportal.inuportal.domain.schedulePoll.service.SchedulePollDisplayUtils.decided;
import static kr.inuappcenterportal.inuportal.domain.schedulePoll.service.SchedulePollDisplayUtils.displayName;
import static kr.inuappcenterportal.inuportal.domain.schedulePoll.service.SchedulePollDisplayUtils.displayStatus;
import static kr.inuappcenterportal.inuportal.domain.schedulePoll.service.SchedulePollDisplayUtils.toOffset;
import static kr.inuappcenterportal.inuportal.domain.schedulePoll.service.SchedulePollDisplayUtils.toSeoul;

@Service
@RequiredArgsConstructor
public class SchedulePollService {

    private static final String DEFAULT_TITLE = "회의 시간 맞추기";
    private static final int MAX_MY_LIST_SIZE = 50;
    private static final int MIN_RANGE_START_MINUTES = 9 * 60;
    private static final int MAX_ONE_TIME_DAYS = 14;
    // 약속 날짜와 마감은 1년 안쪽만 받는다. 터무니없이 먼 날짜가 DB 저장 단계에서 오류로 터지는 것을 막는다.
    private static final int MAX_FUTURE_DAYS = 366;
    private static final Set<Integer> FIXED_DURATIONS = Set.of(30, 60, 90);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final SchedulePollRepository schedulePollRepository;
    private final SchedulePollSubmissionRepository schedulePollSubmissionRepository;
    private final ChatRoomMemberRepository chatRoomMemberRepository;
    private final BlockRepository blockRepository;
    private final SchedulePollResultRepository schedulePollResultRepository;
    private final SchedulePollTransactionService schedulePollTransactionService;
    private final SchedulePollResultService schedulePollResultService;
    private final Clock clock;

    @Value("${schedulePollBaseUrl:https://intip.inuappcenter.kr}")
    private String baseUrl;

    // 1. 조율 생성
    // 형식 오류는 요청 DTO 검증(VALIDATION_ERROR), 규칙 위반은 여기서 INVALID_RANGE / NOT_SHARE_TARGET
    @Transactional
    public SchedulePollCreateResponseDto create(Member member, SchedulePollCreateRequestDto request) {
        LocalDateTime now = LocalDateTime.now(clock);
        validateDuration(request.durationMode(), request.durationMin());

        // 정기 / 일회성 규칙
        if (request.isRecurring()) {
            validateDays(request.days());
        } else {
            validateDates(request.startDate(), request.endDate(), now.toLocalDate());
            validateOneTimeColumns(request.startDate(), request.endDate(), request.days(), request.excludedDates());
        }
        // 시간대: 30분 단위, 09:00 ≤ 시작 < 끝 ≤ 24:00, 회의 길이 이상
        int rangeStart = toRangeMinutes(request.rangeStart());
        int rangeEnd = toRangeMinutes(request.rangeEnd());
        if (rangeStart < MIN_RANGE_START_MINUTES || rangeStart >= rangeEnd
                || rangeEnd - rangeStart < request.durationMin()) {
            throw new SchedulePollException(SchedulePollErrorCode.INVALID_RANGE);
        }
        // 마감: 현재 이후
        LocalDateTime deadlineAt = request.deadlineAt() == null ? null : toSeoul(request.deadlineAt());
        if (deadlineAt != null && (!deadlineAt.isAfter(now) || deadlineAt.isAfter(now.plusDays(MAX_FUTURE_DAYS)))) {
            throw new SchedulePollException(SchedulePollErrorCode.INVALID_RANGE);
        }
        // 채팅방: 내가 참여 중인 방
        if (request.originChatRoomId() != null && !chatRoomMemberRepository.existsByChatRoomIdAndMemberIdAndStatus(
                request.originChatRoomId(), member.getId(), ChatMemberStatus.JOINED)) {
            throw new SchedulePollException(SchedulePollErrorCode.NOT_SHARE_TARGET);
        }

        String title = request.title() == null ? DEFAULT_TITLE : request.title();
        String linkToken = generateLinkToken();
        SchedulePoll poll = request.isRecurring()
                ? SchedulePoll.createRecurring(member, title, request.days(), rangeStart, rangeEnd,
                request.durationMode(), request.durationMin(), deadlineAt, request.originChatRoomId(), linkToken)
                : SchedulePoll.createOneTime(member, title, request.startDate(), request.endDate(),
                request.days(), request.excludedDates(), rangeStart, rangeEnd,
                request.durationMode(), request.durationMin(), deadlineAt, request.originChatRoomId(), linkToken);
        schedulePollRepository.save(poll);

        return new SchedulePollCreateResponseDto(poll.getId(), linkToken, linkUrl(linkToken), poll.getRevision());
    }

    // 2. 조율 조회. 로그인한 사람 누구나 볼 수 있다. 다른 사람의 입력과 히트맵은 넣지 않는다.
    @Transactional(readOnly = true)
    public SchedulePollDetailResponseDto get(Member member, Long pollId) {
        SchedulePoll poll = findPoll(pollId);
        LocalDateTime now = LocalDateTime.now(clock);
        Member creator = poll.getCreator();
        boolean submitted = schedulePollSubmissionRepository.existsByPollIdAndMemberId(pollId, member.getId());

        return new SchedulePollDetailResponseDto(
                poll.getId(),
                poll.getTitle(),
                displayStatus(poll.getStatus(), poll.getDeadlineAt(), now),
                poll.isRecurring(),
                columns(poll),
                SchedulePollSlotUtils.formatMinutes(poll.getRangeStartMinutes()),
                SchedulePollSlotUtils.formatMinutes(poll.getRangeEndMinutes()),
                poll.getDurationMode(),
                poll.getDurationMinutes(),
                toOffset(poll.getDeadlineAt()),
                new SchedulePollDetailResponseDto.Creator(creator.getId(), displayName(creator)),
                creator.getId().equals(member.getId()),
                submitted ? ParticipantStatus.SUBMITTED : null,
                poll.getParticipantCount(),
                SchedulePoll.MAX_PARTICIPANTS,
                linkUrl(poll.getLinkToken()),
                poll.getRevision(),
                resultVersionOrNull(poll.getResultVersion()),
                toOffset(poll.isDeadlinePassed(now) ? poll.getDeadlineAt() : poll.getClosedAt()),
                decided(poll));
    }

    // 3. 변경 확인(폴링). 조회 한 번으로 끝낸다.
    @Transactional(readOnly = true)
    public SchedulePollRevisionResponseDto getRevision(Member member, Long pollId) {
        SchedulePollRepository.RevisionView view = schedulePollRepository.findRevisionView(pollId, member.getId())
                .orElseThrow(() -> new SchedulePollException(SchedulePollErrorCode.POLL_NOT_FOUND));
        LocalDateTime now = LocalDateTime.now(clock);

        return new SchedulePollRevisionResponseDto(
                view.getRevision(),
                displayStatus(view.getStatus(), view.getDeadlineAt(), now),
                resultVersionOrNull(view.getResultVersion()),
                view.getParticipantCount(),
                view.getSubmittedCount() > 0 ? ParticipantStatus.SUBMITTED : null,
                toOffset(view.getDeadlineAt()));
    }

    // 12. 내 조율 목록. 내가 만들었거나 시간을 제출한 조율을 최근에 바뀐 순으로 돌려준다.
    @Transactional(readOnly = true)
    public Page<SchedulePollMyListItemResponseDto> getMine(Member member, MyPollFilter filter, int page, int size) {
        if (page < 0 || size < 1) {
            throw new SchedulePollException(SchedulePollErrorCode.VALIDATION_ERROR);
        }
        LocalDateTime now = LocalDateTime.now(clock);
        Page<SchedulePoll> polls = schedulePollRepository.findMine(member.getId(), filter == MyPollFilter.CLOSED,
                SchedulePollStatus.CLOSED, now, PageRequest.of(page, Math.min(size, MAX_MY_LIST_SIZE)));

        List<Long> pollIds = polls.getContent().stream().map(SchedulePoll::getId).toList();
        Set<Long> submittedPollIds = pollIds.isEmpty()
                ? Set.of()
                : new HashSet<>(schedulePollSubmissionRepository.findSubmittedPollIds(member.getId(), pollIds));

        return polls.map(poll -> new SchedulePollMyListItemResponseDto(
                poll.getId(),
                poll.getTitle(),
                displayStatus(poll.getStatus(), poll.getDeadlineAt(), now),
                poll.getCreator().getId().equals(member.getId()),
                submittedPollIds.contains(poll.getId()) ? ParticipantStatus.SUBMITTED : null,
                poll.getParticipantCount(),
                toOffset(poll.getDeadlineAt()),
                toOffset(poll.getModifiedDate())));
    }

    // 10. 마감 변경·해제·즉시 종료(+ 후보 정하기). 개설자만 할 수 있다.
    // 공통 처리 위에서 돈다. 개설자 확인은 끝났는지 확인보다 먼저 한다(명세서 순서).
    // 트랜잭션은 SchedulePollTransactionService가 연다. 이 메서드에 @Transactional을 붙이지 않는다.
    public SchedulePollRevisionResponseDto update(Member member, Long pollId, SchedulePollUpdateRequestDto request) {
        if (!request.isValidShape()) {
            throw new SchedulePollException(SchedulePollErrorCode.VALIDATION_ERROR);
        }
        SchedulePollUpdateRequestDto.Decided decided = request.getDecided();
        return schedulePollTransactionService.execute(pollId, new SchedulePollTransactionService.Write<>() {

            @Override
            public Optional<SchedulePollRevisionResponseDto> beforeStatusCheck(SchedulePoll poll) {
                if (!poll.getCreator().getId().equals(member.getId())) {
                    throw new SchedulePollException(SchedulePollErrorCode.NOT_HOST);
                }
                // 이미 끝났거나 마감이 지난 조율이라도, 아직 후보를 정하지 않았으면 정하기만 한다.
                // 이미 정했으면 아래 끝났는지 확인에서 409 POLL_CLOSED (한 번 정하면 바꿀 수 없음)
                LocalDateTime now = LocalDateTime.now(clock);
                if (decided != null && !poll.isDecided() && (poll.isClosed() || poll.isDeadlinePassed(now))) {
                    closeAndDecide(poll, decided, now);
                    poll.increaseRevision();
                    return Optional.of(revisionResponse(member, poll));
                }
                return Optional.empty();
            }

            @Override
            public SchedulePollRevisionResponseDto apply(SchedulePoll poll, LocalDateTime now) {
                if (request.isCloseRequest()) {
                    if (decided != null) {
                        closeAndDecide(poll, decided, now);
                    } else {
                        schedulePollTransactionService.close(poll, now);
                    }
                } else {
                    LocalDateTime deadlineAt = request.getDeadlineAt() == null ? null : toSeoul(request.getDeadlineAt());
                    if (deadlineAt != null && (!deadlineAt.isAfter(now) || deadlineAt.isAfter(now.plusDays(MAX_FUTURE_DAYS)))) {
                        throw new SchedulePollException(SchedulePollErrorCode.INVALID_RANGE);
                    }
                    poll.changeDeadline(deadlineAt);
                }
                return revisionResponse(member, poll);
            }
        });
    }

    // 후보를 확인한 뒤 종료하고(이미 끝났으면 건너뜀) 정한 후보를 기록한다.
    // 확인에 실패하면 예외로 트랜잭션 전체가 되돌려져 종료도 되지 않는다.
    // - 결과 없음(참여자 2명 미만) → 409 RESULT_NOT_READY
    // - 최신 결과 번호가 아님 → 409 RESULT_STALE (공유 API와 같음)
    // - 그 순위 후보가 없음 → 400 VALIDATION_ERROR
    private void closeAndDecide(SchedulePoll poll, SchedulePollUpdateRequestDto.Decided decided, LocalDateTime now) {
        if (poll.getResultVersion() == 0) {
            throw new SchedulePollException(SchedulePollErrorCode.RESULT_NOT_READY);
        }
        if (decided.resultVersion() != poll.getResultVersion()) {
            throw new SchedulePollException(SchedulePollErrorCode.RESULT_STALE);
        }
        SchedulePollResult result = schedulePollResultRepository.findByPollIdAndVersion(poll.getId(), decided.resultVersion())
                .orElseThrow(() -> new SchedulePollException(SchedulePollErrorCode.RESULT_STALE));
        SchedulePollResultResponseDto.Candidate candidate =
                schedulePollResultService.findCandidate(result, decided.candidateRank());

        schedulePollTransactionService.close(poll, now);
        poll.decide(result.getVersion(), candidate.rank(), candidate.key(),
                SchedulePollSlotUtils.toMinutes(candidate.start()), SchedulePollSlotUtils.toMinutes(candidate.end()), now);
    }

    // 10번 응답. 3번 폴링 응답과 같은 모양
    private SchedulePollRevisionResponseDto revisionResponse(Member member, SchedulePoll poll) {
        boolean submitted = schedulePollSubmissionRepository.existsByPollIdAndMemberId(poll.getId(), member.getId());
        return new SchedulePollRevisionResponseDto(
                poll.getRevision(),
                poll.getStatus(),
                resultVersionOrNull(poll.getResultVersion()),
                poll.getParticipantCount(),
                submitted ? ParticipantStatus.SUBMITTED : null,
                toOffset(poll.getDeadlineAt()));
    }

    // 4. 링크 미리보기. 비로그인(member == null)도 호출할 수 있고, 참여 처리는 하지 않는다.
    // canEnter는 화면 안내용이며 최종 판정은 제출 API에서 한다.
    @Transactional(readOnly = true)
    public SchedulePollJoinPreviewResponseDto previewByLink(Member member, String token) {
        SchedulePoll poll = schedulePollRepository.findByLinkToken(token)
                .orElseThrow(() -> new SchedulePollException(SchedulePollErrorCode.POLL_NOT_FOUND));
        LocalDateTime now = LocalDateTime.now(clock);
        Member creator = poll.getCreator();
        boolean submitted = member != null
                && schedulePollSubmissionRepository.existsByPollIdAndMemberId(poll.getId(), member.getId());

        JoinBlockReason blockReason = joinBlockReason(poll, member, creator, submitted, now);
        return new SchedulePollJoinPreviewResponseDto(
                poll.getId(),
                poll.getTitle(),
                displayName(creator),
                displayStatus(poll.getStatus(), poll.getDeadlineAt(), now),
                poll.getParticipantCount(),
                SchedulePoll.MAX_PARTICIPANTS,
                toOffset(poll.getDeadlineAt()),
                blockReason == null,
                blockReason,
                submitted ? ParticipantStatus.SUBMITTED : null);
    }

    // 끝남·마감 → 비로그인 → 차단 → 이미 참여자 → 10명 순서로 판정한다. null이면 입력 가능
    private JoinBlockReason joinBlockReason(SchedulePoll poll, Member member, Member creator,
                                            boolean submitted, LocalDateTime now) {
        if (poll.isClosed() || poll.isDeadlinePassed(now)) {
            return JoinBlockReason.CLOSED;
        }
        if (member == null) {
            return null;
        }
        if (isBlockedEitherWay(member, creator)) {
            return JoinBlockReason.BLOCKED;
        }
        if (submitted) {
            return null;
        }
        if (poll.getParticipantCount() >= SchedulePoll.MAX_PARTICIPANTS) {
            return JoinBlockReason.FULL;
        }
        return null;
    }

    // 내가 개설자를 차단했거나 개설자가 나를 차단한 경우
    public boolean isBlockedEitherWay(Member member, Member creator) {
        if (member.getId().equals(creator.getId())) {
            return false;
        }
        return blockRepository.existsByBlockerAndBlocked(member, creator)
                || blockRepository.existsByBlockerAndBlocked(creator, member);
    }

    private SchedulePoll findPoll(Long pollId) {
        return schedulePollRepository.findById(pollId)
                .orElseThrow(() -> new SchedulePollException(SchedulePollErrorCode.POLL_NOT_FOUND));
    }

    // 형식(HH:mm)은 DTO에서 검증했다. 30분 단위가 아니거나 24:00을 넘으면 INVALID_RANGE
    private int toRangeMinutes(String time) {
        try {
            return SchedulePollSlotUtils.toMinutes(time);
        } catch (IllegalArgumentException e) {
            throw new SchedulePollException(SchedulePollErrorCode.INVALID_RANGE);
        }
    }

    // FIXED는 30·60·90 중 하나, AT_LEAST는 30분 단위(30 이상). 정해진 값이 아니면 VALIDATION_ERROR
    // 시간대보다 긴지는 시간대 검사에서 INVALID_RANGE로 본다.
    private void validateDuration(DurationMode mode, int durationMin) {
        boolean valid = mode == DurationMode.FIXED
                ? FIXED_DURATIONS.contains(durationMin)
                : durationMin >= SchedulePollSlotUtils.SLOT_MINUTES && durationMin % SchedulePollSlotUtils.SLOT_MINUTES == 0;
        if (!valid) {
            throw new SchedulePollException(SchedulePollErrorCode.VALIDATION_ERROR);
        }
    }

    // 요일 1~7개, 중복 불가
    private void validateDays(List<PollDay> days) {
        if (days == null || days.isEmpty() || days.stream().anyMatch(Objects::isNull)
                || new HashSet<>(days).size() != days.size()) {
            throw new SchedulePollException(SchedulePollErrorCode.INVALID_RANGE);
        }
    }

    // 오늘 ≤ 시작일 ≤ 종료일, 기간 최대 14일, 시작일은 1년 이내
    private void validateDates(LocalDate startDate, LocalDate endDate, LocalDate today) {
        if (startDate == null || endDate == null || startDate.isBefore(today) || endDate.isBefore(startDate)
                || startDate.isAfter(today.plusDays(MAX_FUTURE_DAYS))
                || ChronoUnit.DAYS.between(startDate, endDate) + 1 > MAX_ONE_TIME_DAYS) {
            throw new SchedulePollException(SchedulePollErrorCode.INVALID_RANGE);
        }
    }

    // 일회성의 요일·뺄 날짜 (기간 검사 뒤에 호출)
    // - 요일: 선택. 빈 값(null)·중복 → INVALID_RANGE (정기 요일 규칙과 같음)
    // - 뺄 날짜: 빈 값(null) → VALIDATION_ERROR, 기간 밖 → INVALID_RANGE. 같은 날짜가 두 번이거나 요일로 이미 빠진 날은 그냥 둔다
    // - 거르고 남는 날이 0개 → INVALID_RANGE
    private void validateOneTimeColumns(LocalDate startDate, LocalDate endDate,
                                        List<PollDay> days, List<LocalDate> excludedDates) {
        if (days != null && (days.stream().anyMatch(Objects::isNull) || new HashSet<>(days).size() != days.size())) {
            throw new SchedulePollException(SchedulePollErrorCode.INVALID_RANGE);
        }
        if (excludedDates != null) {
            if (excludedDates.stream().anyMatch(Objects::isNull)) {
                throw new SchedulePollException(SchedulePollErrorCode.VALIDATION_ERROR);
            }
            if (excludedDates.stream().anyMatch(date -> date.isBefore(startDate) || date.isAfter(endDate))) {
                throw new SchedulePollException(SchedulePollErrorCode.INVALID_RANGE);
            }
        }
        if (SchedulePollSlotUtils.oneTimeDateKeys(startDate, endDate, days, excludedDates).isEmpty()) {
            throw new SchedulePollException(SchedulePollErrorCode.INVALID_RANGE);
        }
    }

    // 22자 URL-safe 랜덤 토큰. 겹치면 다시 만든다.
    private String generateLinkToken() {
        while (true) {
            byte[] bytes = new byte[16];
            RANDOM.nextBytes(bytes);
            String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
            if (!schedulePollRepository.existsByLinkToken(token)) {
                return token;
            }
        }
    }

    private String linkUrl(String linkToken) {
        return baseUrl + "/schedule-polls/join/" + linkToken;
    }

    // 결과가 아직 없으면(내부 값 0) 응답에는 null로 내린다. 제출 응답의 resultVersion과 같은 규칙이다.
    private static Integer resultVersionOrNull(int resultVersion) {
        return resultVersion == 0 ? null : resultVersion;
    }
}
