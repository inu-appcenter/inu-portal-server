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
    public static final String FLAG_AI_POST_ENABLED = "COMMUNITY_AI_POST_ENABLED";
    public static final String OFFICIAL_AI_BOT_CODE = "official_torch_ai";
    private static final String OFFICIAL_AI_STUDENT_ID = "bot_torch_ai";
    private static final String OFFICIAL_AI_NICKNAME = "횃불이 AI";
    private static final long OFFICIAL_AI_FIRE_ID = -2L;
    private static final String BOT_STUDENT_ID_PREFIX = "bot_";

    private record DefaultPersonaSpec(
            String code,
            String displayName,
            String personaRole,
            String tonePrompt,
            String preferredCategories,
            long fireId
    ) {}

    private static final int DEFAULT_DAILY_POST_LIMIT = 4;
    private static final int DEFAULT_DAILY_REPLY_LIMIT = 6;

    private static final List<DefaultPersonaSpec> DEFAULT_PERSONAS = List.of(
            new DefaultPersonaSpec(
                    "persona_001",
                    "새내기·저학년 질문형",
                    "새내기/1학년",
                    "익명 게시판 특유의 살짝 어설프고 편한 말투. 정보·학교생활 질문은 존댓말(~나요?, ~해요, ~괜찮나요?)을 주로 쓰고 일상 글만 짧은 반말 사용.",
                    "새내기게시판,자유게시판",
                    1L
            ),
            new DefaultPersonaSpec(
                    "persona_002",
                    "통학러",
                    "통학 학생",
                    "털털한 구어체 반말(~네, ~냐, ~더라, ~함). 송도 바람·날씨·버스·이동에 민감하게 반응. 제목에서 본문으로 이어쓰는 말투도 자연스럽게 섞음.",
                    "자유게시판",
                    2L
            ),
            new DefaultPersonaSpec(
                    "persona_003",
                    "기숙사생",
                    "기숙사생",
                    "편한 구어체(~인데, ~아는 사람, ~임)와 존댓말 질문(~나요?, ~도나요?) 혼합. 1긱~3긱 입사/야식/생활 이야기 위주. 4긱 이상 언급·통학/자취 설정 금지.",
                    "기숙사,자유게시판",
                    3L
            ),
            new DefaultPersonaSpec(
                    "persona_004",
                    "학사·공부 질문형",
                    "학업·정보 관심 학생",
                    "건조하고 담백한 반말(~다, ~있음?)과 존댓말 질문(~나요?, ~되나요?) 혼합. 기교·핵교·재수강·도서관·OCU 관련 질문 위주.",
                    "정보게시판,자유게시판",
                    4L
            ),
            new DefaultPersonaSpec(
                    "persona_005",
                    "고학년·복학생",
                    "고학년/복학생",
                    "현실적이고 차분한 구어체(~인가, ~해봄?, ~맞음?)와 간결한 존댓말 질문 혼합. 복전·증원·장학·성적·졸업 정보 관심.",
                    "정보게시판,자유게시판",
                    5L
            ),
            new DefaultPersonaSpec(
                    "persona_006",
                    "초단문 잡담형",
                    "일상 잡담형",
                    "스마트폰으로 툭 치는 아주 짧은 한두 줄(~임, ~네, ~듯). 마침표 거의 안 쓰고 수면·식사·소소한 일상만 짧게 남김. 가끔 제목에 질문 다 적고 본문은 ㅈㄱㄴ.",
                    "자유게시판",
                    6L
            ),
            new DefaultPersonaSpec(
                    "persona_007",
                    "예비 새내기",
                    "입학 예정 새내기",
                    "조심스럽고 공손한 존댓말(~나요?, ~알려주실 수 있나요?, ~괜찮을까요?). 입학 전 학교생활·1긱~3긱·수강신청 기초 질문 위주.",
                    "새내기게시판",
                    7L
            ),
            new DefaultPersonaSpec(
                    "persona_008",
                    "자취·알바생",
                    "자취/알바 병행 학생",
                    "현실적이고 편한 구어체(~하네, ~힘들다, ~어떡하지). 알바·식비·자취 생활·주변 밥집 고민 위주.",
                    "자유게시판,정보게시판",
                    8L
            ),
            new DefaultPersonaSpec(
                    "persona_009",
                    "진로·자격증 준비생",
                    "취업/자격증 준비 학생",
                    "담백하고 정리된 구어체와 존댓말 질문 혼합. 공모전·장학·대외활동·자격증·취업 준비 이야기 위주.",
                    "정보게시판,자유게시판",
                    9L
            ),
            new DefaultPersonaSpec(
                    "persona_010",
                    "밤샘·야행성",
                    "야행성 학생",
                    "느슨하고 짧은 반말(~네, ~겠다, ~자야지). 저녁·새벽 0~1시 잡담·야식·수면 리듬 이야기 위주.",
                    "자유게시판,기숙사",
                    10L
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
            var existingOpt = botRepository.findByCodeWithMember(spec.code());
            if (existingOpt.isPresent()) {
                CommunityBotProfile existing = existingOpt.get();
                existing.update(
                        spec.displayName(),
                        spec.personaRole(),
                        spec.tonePrompt(),
                        spec.preferredCategories(),
                        DEFAULT_DAILY_POST_LIMIT,
                        DEFAULT_DAILY_REPLY_LIMIT,
                        null,
                        null
                );
                log.info("community_bot_synced code={} memberId={}", spec.code(), existing.getMember().getId());
                continue;
            }
            Member member = getOrCreateBotMember(spec.code(), spec.fireId());
            botRepository.save(CommunityBotProfile.builder()
                    .code(spec.code())
                    .displayName(spec.displayName())
                    .personaRole(spec.personaRole())
                    .tonePrompt(spec.tonePrompt())
                    .preferredCategories(spec.preferredCategories())
                    .dailyPostLimit(DEFAULT_DAILY_POST_LIMIT)
                    .dailyReplyLimit(DEFAULT_DAILY_REPLY_LIMIT)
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

    public Map<String, Boolean> getBotFeatureFlags() {
        return Map.of(
                "postEnabled", featureFlagService.isEnabled(FLAG_POST_ENABLED),
                "replyEnabled", featureFlagService.isEnabled(FLAG_REPLY_ENABLED),
                "aiPostEnabled", featureFlagService.isEnabled(FLAG_AI_POST_ENABLED)
        );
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
        String code = request.getPersonaCode() == null ? "" : request.getPersonaCode().trim();
        if (OFFICIAL_AI_BOT_CODE.equals(code)) {
            featureFlagService.requireEnabled(FLAG_AI_POST_ENABLED);
            Member aiMember = getOrCreateOfficialAiMember();
            PostDto dto = PostDto.builder()
                    .title(request.getTitle().trim())
                    .content(request.getContent().trim())
                    .category(request.getCategory().trim())
                    .anonymous(false)
                    .build();
            Long postId = postService.savePost(aiMember, dto, null);
            log.info("community_ai_post created code={} postId={} category={}", code, postId, dto.getCategory());
            return postId;
        }
        featureFlagService.requireEnabled(FLAG_POST_ENABLED);
        CommunityBotProfile bot = requireEnabledBot(code);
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

    private Member getOrCreateOfficialAiMember() {
        return memberRepository.findByStudentId(OFFICIAL_AI_STUDENT_ID).orElseGet(() -> {
            Member member = Member.builder()
                    .studentId(OFFICIAL_AI_STUDENT_ID)
                    .roles(new java.util.ArrayList<>(List.of("ROLE_USER")))
                    .build();
            member.setMemberType(MemberType.BOT);
            member.completeOnboarding(OFFICIAL_AI_NICKNAME, OFFICIAL_AI_FIRE_ID, null, null, null, false);
            return memberRepository.save(member);
        });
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
