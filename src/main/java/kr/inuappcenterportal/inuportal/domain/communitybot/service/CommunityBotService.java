package kr.inuappcenterportal.inuportal.domain.communitybot.service;

import kr.inuappcenterportal.inuportal.domain.communitybot.dto.CommunityBotDtos.BotActivityItem;
import kr.inuappcenterportal.inuportal.domain.communitybot.dto.CommunityBotDtos.BotActivityResponse;
import kr.inuappcenterportal.inuportal.domain.communitybot.dto.CommunityBotDtos.BotAdminResponse;
import kr.inuappcenterportal.inuportal.domain.communitybot.dto.CommunityBotDtos.BotConfigResponse;
import kr.inuappcenterportal.inuportal.domain.communitybot.dto.CommunityBotDtos.CandidatePostResponse;
import kr.inuappcenterportal.inuportal.domain.communitybot.dto.CommunityBotDtos.CreateRequest;
import kr.inuappcenterportal.inuportal.domain.communitybot.dto.CommunityBotDtos.InternalPostRequest;
import kr.inuappcenterportal.inuportal.domain.communitybot.dto.CommunityBotDtos.InternalReReplyRequest;
import kr.inuappcenterportal.inuportal.domain.communitybot.dto.CommunityBotDtos.InternalReplyRequest;
import kr.inuappcenterportal.inuportal.domain.communitybot.dto.CommunityBotDtos.UpdateRequest;
import kr.inuappcenterportal.inuportal.domain.communitybot.model.CommunityBotProfile;
import kr.inuappcenterportal.inuportal.domain.communitybot.repository.CommunityBotProfileRepository;
import kr.inuappcenterportal.inuportal.domain.featureflag.service.FeatureFlagService;
import kr.inuappcenterportal.inuportal.domain.member.enums.MemberType;
import kr.inuappcenterportal.inuportal.domain.member.model.Member;
import kr.inuappcenterportal.inuportal.domain.member.repository.MemberRepository;
import kr.inuappcenterportal.inuportal.domain.post.dto.PostDto;
import kr.inuappcenterportal.inuportal.domain.post.model.Post;
import kr.inuappcenterportal.inuportal.domain.post.repository.PostRepository;
import kr.inuappcenterportal.inuportal.domain.post.service.PostService;
import kr.inuappcenterportal.inuportal.domain.reply.dto.ReplyDto;
import kr.inuappcenterportal.inuportal.domain.reply.model.Reply;
import kr.inuappcenterportal.inuportal.domain.reply.repository.ReplyRepository;
import kr.inuappcenterportal.inuportal.domain.reply.service.ReplyService;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyErrorCode;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CommunityBotService {

    public static final String FLAG_POST_ENABLED = "COMMUNITY_BOT_POST_ENABLED";
    public static final String FLAG_REPLY_ENABLED = "COMMUNITY_BOT_REPLY_ENABLED";
    private static final String BOT_STUDENT_ID_PREFIX = "bot_";

    private record DefaultPersonaSpec(
            String code,
            String displayName,
            String personaRole,
            String tonePrompt,
            String preferredCategories,
            long fireId
    ) {}

    private static final List<DefaultPersonaSpec> DEFAULT_PERSONAS = List.of(
            new DefaultPersonaSpec(
                    "persona_001",
                    "저학년 질문형",
                    "1학년",
                    "익명 게시판 특유의 살짝 어설프고 편한 구어체(~나음?, ~안 늦음?, ~어때). 줄임말(복전, 시간표 등)을 자연스럽게 쓰고 교과서 존댓말은 피함.",
                    "자유게시판,수강신청",
                    1L
            ),
            new DefaultPersonaSpec(
                    "persona_002",
                    "통학러",
                    "통학 학생",
                    "털털한 구어체 반말(~네, ~냐, ~더라, ~함). 송도 바람·날씨·버스·이동에 민감하게 반응.",
                    "자유게시판",
                    2L
            ),
            new DefaultPersonaSpec(
                    "persona_003",
                    "기숙사생",
                    "기숙사생",
                    "편한 구어체(~인데, ~아는 사람, ~임). 기숙사·생활원 입사/퇴사·야식·일정 이야기 위주. 통학·자취 언급 금지.",
                    "기숙사,자유게시판",
                    3L
            ),
            new DefaultPersonaSpec(
                    "persona_004",
                    "도서관 상주형",
                    "도서관 자주 가는 학생",
                    "건조하고 담백한 반말(~다, ~있음?, ~어때). 과장·느낌표 없이 학산도서관·시험·공부 관련 질문 위주.",
                    "학산도서관,자유게시판",
                    4L
            ),
            new DefaultPersonaSpec(
                    "persona_005",
                    "고학년·복학생",
                    "고학년/복학생",
                    "현실적이고 차분한 구어체(~인가, ~해봄?, ~맞음?). 장학·전과·예비군·학사일정 정보 관심.",
                    "장학금,수강신청,자유게시판",
                    5L
            ),
            new DefaultPersonaSpec(
                    "persona_006",
                    "초단문 잡담형",
                    "일상 잡담형",
                    "스마트폰으로 툭 치는 아주 짧은 한두 줄(~임, ~네, ~각). 마침표 거의 안 쓰고 소소한 일상만 짧게 남김.",
                    "자유게시판",
                    6L
            )
    );

    private final CommunityBotProfileRepository botRepository;
    private final MemberRepository memberRepository;
    private final PostRepository postRepository;
    private final ReplyRepository replyRepository;
    private final PostService postService;
    private final ReplyService replyService;
    private final FeatureFlagService featureFlagService;

    public List<BotAdminResponse> listBots() {
        LocalDateTime startOfDay = LocalDate.now().atStartOfDay();
        return botRepository.findAllWithMemberOrderByIdAsc().stream()
                .map(bot -> toAdminResponse(bot, startOfDay))
                .toList();
    }

    @Transactional
    public BotAdminResponse createBot(CreateRequest request) {
        String code = request.getCode().trim();
        if (botRepository.existsByCode(code)) {
            throw new MyException(MyErrorCode.DUPLICATE_COMMUNITY_BOT_CODE);
        }
        Member member = getOrCreateBotMember(code);
        CommunityBotProfile bot = botRepository.save(CommunityBotProfile.builder()
                .code(code)
                .displayName(request.getDisplayName().trim())
                .personaRole(request.getPersonaRole().trim())
                .tonePrompt(request.getTonePrompt().trim())
                .preferredCategories(request.getPreferredCategories().trim())
                .dailyPostLimit(request.getDailyPostLimit() != null ? request.getDailyPostLimit() : 1)
                .dailyReplyLimit(request.getDailyReplyLimit() != null ? request.getDailyReplyLimit() : 2)
                .enabled(request.getEnabled() != null ? request.getEnabled() : true)
                .allowBotSeedReply(request.getAllowBotSeedReply() != null ? request.getAllowBotSeedReply() : true)
                .member(member)
                .build());
        return toAdminResponse(bot, LocalDate.now().atStartOfDay());
    }

    @Transactional
    public BotAdminResponse updateBot(Long botId, UpdateRequest request) {
        CommunityBotProfile bot = botRepository.findByIdWithMember(botId)
                .orElseThrow(() -> new MyException(MyErrorCode.COMMUNITY_BOT_NOT_FOUND));
        bot.update(
                request.getDisplayName(),
                request.getPersonaRole(),
                request.getTonePrompt(),
                request.getPreferredCategories(),
                request.getDailyPostLimit(),
                request.getDailyReplyLimit(),
                request.getEnabled(),
                request.getAllowBotSeedReply()
        );
        return toAdminResponse(bot, LocalDate.now().atStartOfDay());
    }

    @Transactional
    public BotAdminResponse toggleBot(Long botId) {
        CommunityBotProfile bot = botRepository.findByIdWithMember(botId)
                .orElseThrow(() -> new MyException(MyErrorCode.COMMUNITY_BOT_NOT_FOUND));
        bot.toggleEnabled();
        return toAdminResponse(bot, LocalDate.now().atStartOfDay());
    }

    @Transactional
    public List<BotAdminResponse> seedDefaultBots() {
        for (DefaultPersonaSpec spec : DEFAULT_PERSONAS) {
            if (botRepository.existsByCode(spec.code())) {
                continue;
            }
            Member member = getOrCreateBotMember(spec.code(), spec.fireId());
            botRepository.save(CommunityBotProfile.builder()
                    .code(spec.code())
                    .displayName(spec.displayName())
                    .personaRole(spec.personaRole())
                    .tonePrompt(spec.tonePrompt())
                    .preferredCategories(spec.preferredCategories())
                    .dailyPostLimit(1)
                    .dailyReplyLimit(2)
                    .enabled(true)
                    .allowBotSeedReply(true)
                    .member(member)
                    .build());
            log.info("community_bot_seeded code={} memberId={}", spec.code(), member.getId());
        }
        return listBots();
    }

    public BotActivityResponse getBotActivity(Long botId) {
        CommunityBotProfile bot = botRepository.findByIdWithMember(botId)
                .orElseThrow(() -> new MyException(MyErrorCode.COMMUNITY_BOT_NOT_FOUND));
        Member member = bot.getMember();
        PageRequest limit = PageRequest.of(0, 20);

        List<BotActivityItem> posts = postRepository.findByMemberAndIsDeletedFalseOrderByIdDesc(member, limit).stream()
                .map(p -> new BotActivityItem(
                        "POST",
                        p.getId(),
                        p.getId(),
                        p.getCategory(),
                        p.getTitle(),
                        p.getContent(),
                        p.getCreateDate() != null ? p.getCreateDate().toString() : ""
                ))
                .toList();

        List<BotActivityItem> replies = replyRepository.findRecentByMember(member, limit).stream()
                .map(r -> new BotActivityItem(
                        r.getReply() == null ? "REPLY" : "RE_REPLY",
                        r.getId(),
                        r.getPost() != null ? r.getPost().getId() : null,
                        r.getPost() != null ? r.getPost().getCategory() : "",
                        r.getPost() != null ? r.getPost().getTitle() : "",
                        r.getContent(),
                        r.getCreateDate() != null ? r.getCreateDate().toString() : ""
                ))
                .toList();

        return new BotActivityResponse(bot.getId(), bot.getCode(), bot.getDisplayName(), posts, replies);
    }

    @Transactional
    public void deleteBotPost(Member admin, Long postId) {
        Post post = postRepository.findByIdAndIsDeletedFalse(postId)
                .orElseThrow(() -> new MyException(MyErrorCode.POST_NOT_FOUND));
        if (post.getMember() == null || post.getMember().getMemberType() != MemberType.BOT) {
            throw new MyException(MyErrorCode.HAS_NOT_POST_AUTHORIZATION);
        }
        postService.delete(admin, postId);
    }

    @Transactional
    public void deleteBotReply(Long replyId) {
        Reply reply = replyRepository.findByIdAndIsDeletedFalse(replyId)
                .orElseThrow(() -> new MyException(MyErrorCode.REPLY_NOT_FOUND));
        if (reply.getMember() == null || reply.getMember().getMemberType() != MemberType.BOT) {
            throw new MyException(MyErrorCode.HAS_NOT_REPLY_AUTHORIZATION);
        }
        Post post = postRepository.findByIdAndIsDeletedFalse(reply.getPost().getId())
                .orElseThrow(() -> new MyException(MyErrorCode.POST_NOT_FOUND));
        post.downReplyCount();
        reply.onDelete();
    }

    public List<BotConfigResponse> getActiveBotConfigs() {
        LocalDateTime startOfDay = LocalDate.now().atStartOfDay();
        return botRepository.findAllEnabledWithMember().stream()
                .map(bot -> new BotConfigResponse(
                        bot.getCode(),
                        bot.getDisplayName(),
                        bot.getPersonaRole(),
                        bot.getTonePrompt(),
                        bot.getPreferredCategories(),
                        bot.getDailyPostLimit(),
                        bot.getDailyReplyLimit(),
                        bot.getAllowBotSeedReply(),
                        postRepository.countActiveByMemberSince(bot.getMember(), startOfDay),
                        replyRepository.countActiveByMemberSince(bot.getMember(), startOfDay)
                ))
                .toList();
    }

    public List<CandidatePostResponse> getReplyCandidates(int hours, int maxReplies) {
        int safeHours = Math.max(1, Math.min(hours, 48));
        int safeMaxReplies = Math.max(0, Math.min(maxReplies, 10));
        LocalDateTime since = LocalDateTime.now().minusHours(safeHours);

        Map<Long, String> botCodeByMemberId = botRepository.findAllWithMemberOrderByIdAsc().stream()
                .collect(Collectors.toMap(b -> b.getMember().getId(), CommunityBotProfile::getCode, (a, b) -> a));

        List<Post> posts = postRepository.findReplyCandidates(since, safeMaxReplies, PageRequest.of(0, 30));
        return posts.stream().map(post -> {
            Member author = post.getMember();
            boolean authorIsBot = author != null && author.getMemberType() == MemberType.BOT;
            String authorBotCode = (authorIsBot && author != null) ? botCodeByMemberId.get(author.getId()) : null;
            long botReplyCount = replyRepository.countBotRepliesByPost(post);
            return new CandidatePostResponse(
                    post.getId(),
                    post.getCategory(),
                    post.getTitle(),
                    post.getContent(),
                    post.getCreateDate() != null ? post.getCreateDate().toString() : "",
                    post.getReplyCount() != null ? post.getReplyCount() : 0L,
                    authorIsBot,
                    authorBotCode,
                    botReplyCount
            );
        }).toList();
    }

    @Transactional
    public Long createInternalPost(InternalPostRequest request) throws NoSuchAlgorithmException, IOException {
        featureFlagService.requireEnabled(FLAG_POST_ENABLED);
        CommunityBotProfile bot = requireEnabledBot(request.getPersonaCode());
        PostDto dto = PostDto.builder()
                .title(request.getTitle().trim())
                .content(request.getContent().trim())
                .category(request.getCategory().trim())
                .anonymous(request.getAnonymous() == null || request.getAnonymous())
                .build();
        Long postId = postService.savePost(bot.getMember(), dto, null);
        log.info("community_bot_post created code={} postId={} category={}", bot.getCode(), postId, dto.getCategory());
        return postId;
    }

    @Transactional
    public Long createInternalReply(InternalReplyRequest request) {
        featureFlagService.requireEnabled(FLAG_REPLY_ENABLED);
        if (request.getPostId() == null) {
            throw new MyException(MyErrorCode.INVALID_INPUT);
        }
        CommunityBotProfile bot = requireEnabledBot(request.getPersonaCode());
        ReplyDto dto = ReplyDto.builder()
                .content(request.getContent().trim())
                .anonymous(request.getAnonymous() == null || request.getAnonymous())
                .build();
        Long replyId = replyService.saveReply(bot.getMember(), dto, request.getPostId());
        log.info("community_bot_reply created code={} postId={} replyId={}", bot.getCode(), request.getPostId(), replyId);
        return replyId;
    }

    @Transactional
    public Long createInternalReReply(InternalReReplyRequest request) {
        featureFlagService.requireEnabled(FLAG_REPLY_ENABLED);
        if (request.getReplyId() == null) {
            throw new MyException(MyErrorCode.INVALID_INPUT);
        }
        CommunityBotProfile bot = requireEnabledBot(request.getPersonaCode());
        ReplyDto dto = ReplyDto.builder()
                .content(request.getContent().trim())
                .anonymous(request.getAnonymous() == null || request.getAnonymous())
                .build();
        Long reReplyId = replyService.saveReReply(bot.getMember(), dto, request.getReplyId());
        log.info("community_bot_re_reply created code={} parentReplyId={} replyId={}", bot.getCode(), request.getReplyId(), reReplyId);
        return reReplyId;
    }

    private CommunityBotProfile requireEnabledBot(String code) {
        CommunityBotProfile bot = botRepository.findByCodeWithMember(code.trim())
                .orElseThrow(() -> new MyException(MyErrorCode.COMMUNITY_BOT_NOT_FOUND));
        if (!Boolean.TRUE.equals(bot.getEnabled())) {
            throw new MyException(MyErrorCode.COMMUNITY_BOT_DISABLED);
        }
        return bot;
    }

    private Member getOrCreateBotMember(String code) {
        return getOrCreateBotMember(code, 1L);
    }

    private Member getOrCreateBotMember(String code, long fireId) {
        String studentId = BOT_STUDENT_ID_PREFIX + code;
        return memberRepository.findByStudentId(studentId).orElseGet(() -> {
            Member member = Member.builder()
                    .studentId(studentId)
                    .roles(new java.util.ArrayList<>(List.of("ROLE_USER")))
                    .build();
            member.setMemberType(MemberType.BOT);
            member.completeOnboarding(studentId, fireId, null, null, null, false);
            return memberRepository.save(member);
        });
    }

    private BotAdminResponse toAdminResponse(CommunityBotProfile bot, LocalDateTime startOfDay) {
        Member member = bot.getMember();
        return new BotAdminResponse(
                bot.getId(),
                bot.getCode(),
                bot.getDisplayName(),
                bot.getPersonaRole(),
                bot.getTonePrompt(),
                bot.getPreferredCategories(),
                bot.getDailyPostLimit(),
                bot.getDailyReplyLimit(),
                bot.getEnabled(),
                bot.getAllowBotSeedReply(),
                member.getId(),
                postRepository.countActiveByMemberSince(member, startOfDay),
                replyRepository.countActiveByMemberSince(member, startOfDay),
                postRepository.countActiveByMember(member),
                replyRepository.countActiveByMember(member),
                bot.getUpdatedAt() != null ? bot.getUpdatedAt().toString() : ""
        );
    }
}
