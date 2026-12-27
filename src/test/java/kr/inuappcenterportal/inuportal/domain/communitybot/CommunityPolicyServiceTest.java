package kr.inuappcenterportal.inuportal.domain.communitybot;

import com.fasterxml.jackson.databind.ObjectMapper;
import kr.inuappcenterportal.inuportal.domain.category.enums.CategoryType;
import kr.inuappcenterportal.inuportal.domain.category.model.Category;
import kr.inuappcenterportal.inuportal.domain.category.repository.CategoryRepository;
import kr.inuappcenterportal.inuportal.domain.communitybot.dto.CommunityPolicyDtos.PolicyResponse;
import kr.inuappcenterportal.inuportal.domain.communitybot.dto.CommunityPolicyDtos.RoundupThemeDto;
import kr.inuappcenterportal.inuportal.domain.communitybot.dto.CommunityPolicyDtos.RuntimeConfigResponse;
import kr.inuappcenterportal.inuportal.domain.communitybot.dto.CommunityPolicyDtos.UpdateFlagsRequest;
import kr.inuappcenterportal.inuportal.domain.communitybot.dto.CommunityPolicyDtos.UpdatePolicyRequest;
import kr.inuappcenterportal.inuportal.domain.communitybot.model.CommunityBotPolicy;
import kr.inuappcenterportal.inuportal.domain.communitybot.repository.CommunityBotPolicyRepository;
import kr.inuappcenterportal.inuportal.domain.communitybot.repository.CommunityBotProfileRepository;
import kr.inuappcenterportal.inuportal.domain.communitybot.service.CommunityBotService;
import kr.inuappcenterportal.inuportal.domain.communitybot.service.CommunityPolicyService;
import kr.inuappcenterportal.inuportal.domain.featureflag.service.FeatureFlagService;
import kr.inuappcenterportal.inuportal.domain.post.repository.PostRepository;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyErrorCode;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CommunityPolicyServiceTest {

    @Mock CommunityBotPolicyRepository policyRepository;
    @Mock CategoryRepository categoryRepository;
    @Mock CommunityBotProfileRepository botProfileRepository;
    @Mock PostRepository postRepository;
    @Mock FeatureFlagService featureFlagService;

    private CommunityPolicyService service;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        service = new CommunityPolicyService(
                policyRepository,
                categoryRepository,
                botProfileRepository,
                postRepository,
                featureFlagService,
                objectMapper
        );
    }

    @Test
    @DisplayName("런타임 설정 조회 - botPostEnabled/aiPostEnabled별로 허용 게시판을 분리 반환한다")
    void buildRuntimeConfigFiltersCategoriesByTrack() {
        when(policyRepository.findById(CommunityBotPolicy.SINGLETON_ID)).thenReturn(Optional.empty());
        when(policyRepository.save(any(CommunityBotPolicy.class))).thenAnswer(inv -> inv.getArgument(0));
        when(featureFlagService.isEnabled(CommunityBotService.FLAG_POST_ENABLED)).thenReturn(true);
        when(featureFlagService.isEnabled(CommunityBotService.FLAG_REPLY_ENABLED)).thenReturn(false);
        when(featureFlagService.isEnabled(CommunityBotService.FLAG_AI_POST_ENABLED)).thenReturn(true);

        Category free = Category.builder().category("자유게시판").type(CategoryType.POST)
                .botPostEnabled(true).aiPostEnabled(false).botGuide("일상").build();
        Category info = Category.builder().category("정보게시판").type(CategoryType.POST)
                .botPostEnabled(true).aiPostEnabled(true).botGuide("정보").build();
        Category market = Category.builder().category("장터게시판").type(CategoryType.POST)
                .botPostEnabled(false).aiPostEnabled(false).botGuide(null).build();
        when(categoryRepository.findAllByType(CategoryType.POST)).thenReturn(List.of(free, info, market));

        RuntimeConfigResponse cfg = service.buildRuntimeConfig();

        assertThat(cfg.getFlags().get("postEnabled")).isTrue();
        assertThat(cfg.getFlags().get("replyEnabled")).isFalse();
        assertThat(cfg.getFlags().get("aiPostEnabled")).isTrue();
        assertThat(cfg.getBotCategories()).extracting("name").containsExactly("자유게시판", "정보게시판");
        assertThat(cfg.getAiCategories()).extracting("name").containsExactly("정보게시판");
        assertThat(cfg.getPolicy().getRoundupThemes()).hasSize(5);
    }

    @Test
    @DisplayName("정책 수정 - push 점수가 post 점수보다 낮으면 INVALID_INPUT 예외")
    void updatePolicyRejectsPushLowerThanPost() {
        UpdatePolicyRequest req = new UpdatePolicyRequest(
                20, 8, 2, 35, 4, 120, 80, 70, 8, 22, List.of()
        );
        assertThatThrownBy(() -> service.updatePolicy(req))
                .isInstanceOf(MyException.class)
                .hasFieldOrPropertyWithValue("errorCode", MyErrorCode.INVALID_INPUT);
    }

    @Test
    @DisplayName("정책 수정 - 존재하지 않는 게시판을 테마 대상으로 지정하면 INVALID_INPUT 예외")
    void updatePolicyRejectsUnknownBoardCategory() {
        when(categoryRepository.existsByCategoryAndType("없는게시판", CategoryType.POST)).thenReturn(false);
        UpdatePolicyRequest req = new UpdatePolicyRequest(
                20, 8, 2, 35, 4, 120, 75, 88, 8, 22,
                List.of(new RoundupThemeDto("테스트", "없는게시판", List.of("테스트"), ""))
        );
        assertThatThrownBy(() -> service.updatePolicy(req))
                .isInstanceOf(MyException.class)
                .hasFieldOrPropertyWithValue("errorCode", MyErrorCode.INVALID_INPUT);
    }

    @Test
    @DisplayName("카테고리 이름 변경 동기화 - roundupThemesJson 내 boardCategory가 일괄 치환된다")
    void replaceRoundupBoardCategoryUpdatesThemeJson() throws Exception {
        String json = objectMapper.writeValueAsString(List.of(
                new RoundupThemeDto("기숙사", "구기숙사", List.of("기숙사", "생활원"), "기숙사 규정"),
                new RoundupThemeDto("장학", "정보게시판", List.of("장학"), "")
        ));
        CommunityBotPolicy existing = CommunityBotPolicy.builder()
                .id(CommunityBotPolicy.SINGLETON_ID)
                .dailyPostLimit(20).activeStartHour(8).activeEndHour(2).campusFactRatio(35)
                .aiDailyPostLimit(4).aiMinGapMinutes(120).aiPostScoreThreshold(75).aiPushScoreThreshold(88)
                .aiActiveStartHour(8).aiActiveEndHour(22)
                .roundupThemesJson(json)
                .build();
        when(policyRepository.findById(CommunityBotPolicy.SINGLETON_ID)).thenReturn(Optional.of(existing));

        service.replaceRoundupBoardCategory("구기숙사", "기숙사");

        assertThat(existing.getRoundupThemesJson()).contains("\"boardCategory\":\"기숙사\"");
        assertThat(existing.getRoundupThemesJson()).doesNotContain("구기숙사");
    }

    @Test
    @DisplayName("마스터 스위치 토글 - 전달된 플래그만 FeatureFlagService.setEnabled 호출")
    void updateFlagsUpdatesOnlyProvidedFlags() {
        service.updateFlags(new UpdateFlagsRequest(true, null, false));

        verify(featureFlagService).setEnabled(eq(CommunityBotService.FLAG_POST_ENABLED), eq(true), any());
        verify(featureFlagService).setEnabled(eq(CommunityBotService.FLAG_AI_POST_ENABLED), eq(false), any());
    }
}
