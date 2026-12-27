package kr.inuappcenterportal.inuportal.domain.communitybot.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import kr.inuappcenterportal.inuportal.domain.category.enums.CategoryType;
import kr.inuappcenterportal.inuportal.domain.category.model.Category;
import kr.inuappcenterportal.inuportal.domain.category.repository.CategoryRepository;
import kr.inuappcenterportal.inuportal.domain.communitybot.dto.CommunityPolicyDtos.PolicyOverviewResponse;
import kr.inuappcenterportal.inuportal.domain.communitybot.dto.CommunityPolicyDtos.PolicyResponse;
import kr.inuappcenterportal.inuportal.domain.communitybot.dto.CommunityPolicyDtos.RoundupThemeDto;
import kr.inuappcenterportal.inuportal.domain.communitybot.dto.CommunityPolicyDtos.RuntimeCategoryDto;
import kr.inuappcenterportal.inuportal.domain.communitybot.dto.CommunityPolicyDtos.RuntimeConfigResponse;
import kr.inuappcenterportal.inuportal.domain.communitybot.dto.CommunityPolicyDtos.UpdateFlagsRequest;
import kr.inuappcenterportal.inuportal.domain.communitybot.dto.CommunityPolicyDtos.UpdatePolicyRequest;
import kr.inuappcenterportal.inuportal.domain.communitybot.model.CommunityBotPolicy;
import kr.inuappcenterportal.inuportal.domain.communitybot.model.CommunityBotProfile;
import kr.inuappcenterportal.inuportal.domain.communitybot.repository.CommunityBotPolicyRepository;
import kr.inuappcenterportal.inuportal.domain.communitybot.repository.CommunityBotProfileRepository;
import kr.inuappcenterportal.inuportal.domain.featureflag.service.FeatureFlagService;
import kr.inuappcenterportal.inuportal.domain.post.repository.PostRepository;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyErrorCode;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CommunityPolicyService {

    public static final int DEFAULT_DAILY_POST_LIMIT = 20;
    public static final int DEFAULT_ACTIVE_START_HOUR = 8;
    public static final int DEFAULT_ACTIVE_END_HOUR = 2;
    public static final int DEFAULT_CAMPUS_FACT_RATIO = 35;

    public static final int DEFAULT_AI_DAILY_POST_LIMIT = 4;
    public static final int DEFAULT_AI_MIN_GAP_MINUTES = 120;
    public static final int DEFAULT_AI_POST_SCORE_THRESHOLD = 75;
    public static final int DEFAULT_AI_PUSH_SCORE_THRESHOLD = 88;
    public static final int DEFAULT_AI_ACTIVE_START_HOUR = 8;
    public static final int DEFAULT_AI_ACTIVE_END_HOUR = 22;

    private static final List<RoundupThemeDto> DEFAULT_ROUNDUP_THEMES = List.of(
            new RoundupThemeDto(
                    "새내기/신입생",
                    "새내기게시판",
                    List.of("신입생", "새내기", "입학", "오리엔테이션", "새터", "신입학"),
                    "인천대학교 신입생 수강신청 학번 조회 입학 준비 안내"
            ),
            new RoundupThemeDto(
                    "장학/근로",
                    "정보게시판",
                    List.of("장학", "근로", "교육봉사", "재단"),
                    "인천대학교 교외장학금 국가장학금 중복수혜 주의사항"
            ),
            new RoundupThemeDto(
                    "기숙사",
                    "기숙사",
                    List.of("기숙사", "생활원", "입사", "퇴사"),
                    "인천대학교 생활원 기숙사 입사 제출 서류 결핵검사 규정"
            ),
            new RoundupThemeDto(
                    "학사/일정",
                    "정보게시판",
                    List.of("수강", "전과", "복수전공", "계절학기", "졸업", "학사", "성적"),
                    "인천대학교 학사일정 전과 복수전공 신청 기본 자격"
            ),
            new RoundupThemeDto(
                    "공모전/대외활동",
                    "정보게시판",
                    List.of("공모전", "대외활동", "서포터즈", "모집"),
                    "인천대학교 학생 비교과 공모전 참여 안내"
            )
    );

    private final CommunityBotPolicyRepository policyRepository;
    private final CategoryRepository categoryRepository;
    private final CommunityBotProfileRepository botProfileRepository;
    private final PostRepository postRepository;
    private final FeatureFlagService featureFlagService;
    private final ObjectMapper objectMapper;

    @Transactional
    public CommunityBotPolicy getOrCreatePolicy() {
        return policyRepository.findById(CommunityBotPolicy.SINGLETON_ID)
                .orElseGet(() -> policyRepository.save(CommunityBotPolicy.builder()
                        .id(CommunityBotPolicy.SINGLETON_ID)
                        .dailyPostLimit(DEFAULT_DAILY_POST_LIMIT)
                        .activeStartHour(DEFAULT_ACTIVE_START_HOUR)
                        .activeEndHour(DEFAULT_ACTIVE_END_HOUR)
                        .campusFactRatio(DEFAULT_CAMPUS_FACT_RATIO)
                        .aiDailyPostLimit(DEFAULT_AI_DAILY_POST_LIMIT)
                        .aiMinGapMinutes(DEFAULT_AI_MIN_GAP_MINUTES)
                        .aiPostScoreThreshold(DEFAULT_AI_POST_SCORE_THRESHOLD)
                        .aiPushScoreThreshold(DEFAULT_AI_PUSH_SCORE_THRESHOLD)
                        .aiActiveStartHour(DEFAULT_AI_ACTIVE_START_HOUR)
                        .aiActiveEndHour(DEFAULT_AI_ACTIVE_END_HOUR)
                        .roundupThemesJson(serializeThemes(DEFAULT_ROUNDUP_THEMES))
                        .build()));
    }

    @Transactional
    public PolicyOverviewResponse getPolicyOverview() {
        CommunityBotPolicy policy = getOrCreatePolicy();
        Map<String, Boolean> flags = currentFlags();
        LocalDateTime startOfDay = LocalDate.now().atStartOfDay();
        long todayBotPosts = 0L;
        long todayAiPosts = 0L;

        for (CommunityBotProfile bot : botProfileRepository.findAllWithMemberOrderByIdAsc()) {
            long count = postRepository.countActiveByMemberSince(bot.getMember(), startOfDay);
            if (CommunityBotService.OFFICIAL_AI_BOT_CODE.equals(bot.getCode())) {
                todayAiPosts += count;
            } else {
                todayBotPosts += count;
            }
        }
        return new PolicyOverviewResponse(flags, toPolicyResponse(policy), todayBotPosts, todayAiPosts);
    }

    @Transactional
    public PolicyResponse updatePolicy(UpdatePolicyRequest request) {
        if (request.getAiPushScoreThreshold() < request.getAiPostScoreThreshold()) {
            throw new MyException(MyErrorCode.INVALID_INPUT);
        }
        List<RoundupThemeDto> sanitizedThemes = validateAndSanitizeThemes(request.getRoundupThemes());
        CommunityBotPolicy policy = getOrCreatePolicy();
        policy.update(
                request.getDailyPostLimit(),
                request.getActiveStartHour(),
                request.getActiveEndHour(),
                request.getCampusFactRatio(),
                request.getAiDailyPostLimit(),
                request.getAiMinGapMinutes(),
                request.getAiPostScoreThreshold(),
                request.getAiPushScoreThreshold(),
                request.getAiActiveStartHour(),
                request.getAiActiveEndHour(),
                serializeThemes(sanitizedThemes)
        );
        log.info("community_policy_updated dailyLimit={} aiDailyLimit={} aiScore={}/{} themes={}",
                policy.getDailyPostLimit(), policy.getAiDailyPostLimit(),
                policy.getAiPostScoreThreshold(), policy.getAiPushScoreThreshold(), sanitizedThemes.size());
        return toPolicyResponse(policy);
    }

    @Transactional
    public Map<String, Boolean> updateFlags(UpdateFlagsRequest request) {
        if (request.getPostEnabled() != null) {
            featureFlagService.setEnabled(
                    CommunityBotService.FLAG_POST_ENABLED,
                    request.getPostEnabled(),
                    "커뮤니티 트랙 1 익명 봇 자동 글 발행 활성화"
            );
        }
        if (request.getReplyEnabled() != null) {
            featureFlagService.setEnabled(
                    CommunityBotService.FLAG_REPLY_ENABLED,
                    request.getReplyEnabled(),
                    "커뮤니티 트랙 1 익명 봇 자동 댓글 활성화"
            );
        }
        if (request.getAiPostEnabled() != null) {
            featureFlagService.setEnabled(
                    CommunityBotService.FLAG_AI_POST_ENABLED,
                    request.getAiPostEnabled(),
                    "커뮤니티 트랙 2 횃불이 AI 이슈 큐레이션 활성화"
            );
        }
        Map<String, Boolean> flags = currentFlags();
        log.info("community_bot_flags_updated post={} reply={} ai={}",
                flags.get("postEnabled"), flags.get("replyEnabled"), flags.get("aiPostEnabled"));
        return flags;
    }

    @Transactional
    public RuntimeConfigResponse buildRuntimeConfig() {
        CommunityBotPolicy policy = getOrCreatePolicy();
        List<Category> postCategories = categoryRepository.findAllByType(CategoryType.POST);

        List<RuntimeCategoryDto> botCategories = postCategories.stream()
                .filter(Category::isBotPostEnabled)
                .map(c -> new RuntimeCategoryDto(c.getCategory(), c.getBotGuide() != null ? c.getBotGuide() : ""))
                .toList();

        List<RuntimeCategoryDto> aiCategories = postCategories.stream()
                .filter(Category::isAiPostEnabled)
                .map(c -> new RuntimeCategoryDto(c.getCategory(), c.getBotGuide() != null ? c.getBotGuide() : ""))
                .toList();

        return new RuntimeConfigResponse(currentFlags(), botCategories, aiCategories, toPolicyResponse(policy));
    }

    @Transactional
    public void replaceRoundupBoardCategory(String oldName, String newName) {
        if (oldName == null || newName == null || oldName.equals(newName)) {
            return;
        }
        policyRepository.findById(CommunityBotPolicy.SINGLETON_ID).ifPresent(policy -> {
            List<RoundupThemeDto> themes = deserializeThemes(policy.getRoundupThemesJson());
            boolean changed = false;
            List<RoundupThemeDto> updated = new ArrayList<>(themes.size());
            for (RoundupThemeDto t : themes) {
                if (oldName.equals(t.getBoardCategory())) {
                    updated.add(new RoundupThemeDto(t.getTheme(), newName, t.getKeywords(), t.getDefaultRagQuery()));
                    changed = true;
                } else {
                    updated.add(t);
                }
            }
            if (changed) {
                policy.updateRoundupThemesJson(serializeThemes(updated));
                log.info("community_policy_roundup_category_replaced from={} to={}", oldName, newName);
            }
        });
    }

    private Map<String, Boolean> currentFlags() {
        return Map.of(
                "postEnabled", featureFlagService.isEnabled(CommunityBotService.FLAG_POST_ENABLED),
                "replyEnabled", featureFlagService.isEnabled(CommunityBotService.FLAG_REPLY_ENABLED),
                "aiPostEnabled", featureFlagService.isEnabled(CommunityBotService.FLAG_AI_POST_ENABLED)
        );
    }

    private List<RoundupThemeDto> validateAndSanitizeThemes(List<RoundupThemeDto> rawThemes) {
        if (rawThemes == null) {
            return DEFAULT_ROUNDUP_THEMES;
        }
        List<RoundupThemeDto> result = new ArrayList<>(rawThemes.size());
        for (RoundupThemeDto raw : rawThemes) {
            String theme = raw.getTheme() != null ? raw.getTheme().trim() : "";
            String boardCategory = raw.getBoardCategory() != null ? raw.getBoardCategory().trim() : "";
            if (theme.isEmpty() || boardCategory.isEmpty()) {
                throw new MyException(MyErrorCode.INVALID_INPUT);
            }
            if (!categoryRepository.existsByCategoryAndType(boardCategory, CategoryType.POST)) {
                throw new MyException(MyErrorCode.INVALID_INPUT);
            }
            List<String> keywords = raw.getKeywords() == null ? List.of() : raw.getKeywords().stream()
                    .map(k -> k == null ? "" : k.trim())
                    .filter(k -> !k.isEmpty())
                    .distinct()
                    .toList();
            if (keywords.isEmpty()) {
                throw new MyException(MyErrorCode.INVALID_INPUT);
            }
            String ragQuery = raw.getDefaultRagQuery() != null ? raw.getDefaultRagQuery().trim() : "";
            result.add(new RoundupThemeDto(theme, boardCategory, keywords, ragQuery));
        }
        return result;
    }

    private PolicyResponse toPolicyResponse(CommunityBotPolicy policy) {
        return new PolicyResponse(
                policy.getDailyPostLimit(),
                policy.getActiveStartHour(),
                policy.getActiveEndHour(),
                policy.getCampusFactRatio(),
                policy.getAiDailyPostLimit(),
                policy.getAiMinGapMinutes(),
                policy.getAiPostScoreThreshold(),
                policy.getAiPushScoreThreshold(),
                policy.getAiActiveStartHour(),
                policy.getAiActiveEndHour(),
                deserializeThemes(policy.getRoundupThemesJson())
        );
    }

    private String serializeThemes(List<RoundupThemeDto> themes) {
        try {
            return objectMapper.writeValueAsString(themes);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("roundupThemes 직렬화 실패", e);
        }
    }

    private List<RoundupThemeDto> deserializeThemes(String json) {
        if (json == null || json.isBlank()) {
            return DEFAULT_ROUNDUP_THEMES;
        }
        try {
            List<RoundupThemeDto> parsed = objectMapper.readValue(json, new TypeReference<>() {});
            return parsed != null ? parsed : DEFAULT_ROUNDUP_THEMES;
        } catch (Exception e) {
            log.warn("community_policy_themes_parse_failed fallback=default error={}", e.getMessage());
            return DEFAULT_ROUNDUP_THEMES;
        }
    }
}
