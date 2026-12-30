package kr.inuappcenterportal.inuportal.domain.communitybot;

import kr.inuappcenterportal.inuportal.domain.communitybot.controller.InternalCommunityController;
import kr.inuappcenterportal.inuportal.domain.communitybot.dto.CommunityBotDtos.InternalPostRequest;
import kr.inuappcenterportal.inuportal.domain.communitybot.model.CommunityBotProfile;
import kr.inuappcenterportal.inuportal.domain.communitybot.repository.CommunityBotProfileRepository;
import kr.inuappcenterportal.inuportal.domain.communitybot.service.CommunityBotService;
import kr.inuappcenterportal.inuportal.domain.communitybot.service.CommunityPolicyService;
import kr.inuappcenterportal.inuportal.domain.featureflag.service.FeatureFlagService;
import kr.inuappcenterportal.inuportal.domain.member.enums.MemberType;
import kr.inuappcenterportal.inuportal.domain.member.model.Member;
import kr.inuappcenterportal.inuportal.domain.member.repository.MemberRepository;
import kr.inuappcenterportal.inuportal.domain.post.dto.PostDto;
import kr.inuappcenterportal.inuportal.domain.post.repository.PostRepository;
import kr.inuappcenterportal.inuportal.domain.post.service.PostService;
import kr.inuappcenterportal.inuportal.domain.reply.repository.ReplyRepository;
import kr.inuappcenterportal.inuportal.domain.reply.service.ReplyService;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyErrorCode;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CommunityBotServiceTest {

    @Mock CommunityBotProfileRepository botRepository;
    @Mock MemberRepository memberRepository;
    @Mock PostRepository postRepository;
    @Mock ReplyRepository replyRepository;
    @Mock PostService postService;
    @Mock ReplyService replyService;
    @Mock FeatureFlagService featureFlagService;
    @Mock CommunityPolicyService communityPolicyService;

    @InjectMocks CommunityBotService communityBotService;

    private CommunityBotProfile sampleBot(boolean enabled) {
        Member member = Member.builder().studentId("bot_persona_001").roles(List.of("ROLE_USER")).build();
        member.setMemberType(MemberType.BOT);
        ReflectionTestUtils.setField(member, "id", 99L);
        return CommunityBotProfile.builder()
                .code("persona_001")
                .displayName("저학년 질문형")
                .personaRole("1학년")
                .tonePrompt("편한 구어체")
                .preferredCategories("자유게시판")
                .dailyPostLimit(1)
                .dailyReplyLimit(2)
                .enabled(enabled)
                .allowBotSeedReply(true)
                .member(member)
                .build();
    }

    @Test
    @DisplayName("내부 글 발행 - FeatureFlag 비활성이면 FEATURE_DISABLED 예외")
    void createInternalPostBlockedWhenFlagDisabled() {
        InternalPostRequest req = new InternalPostRequest();
        ReflectionTestUtils.setField(req, "personaCode", "persona_001");
        ReflectionTestUtils.setField(req, "title", "오늘 날씨");
        ReflectionTestUtils.setField(req, "content", "바람 많이 부네");
        ReflectionTestUtils.setField(req, "category", "자유게시판");

        doThrow(new MyException(MyErrorCode.FEATURE_DISABLED))
                .when(featureFlagService).requireEnabled(CommunityBotService.FLAG_POST_ENABLED);

        assertThatThrownBy(() -> communityBotService.createInternalPost(req))
                .isInstanceOf(MyException.class)
                .extracting(e -> ((MyException) e).getErrorCode())
                .isEqualTo(MyErrorCode.FEATURE_DISABLED);
    }

    @Test
    @DisplayName("내부 글 발행 - 비활성화된 봇이면 COMMUNITY_BOT_DISABLED 예외")
    void createInternalPostBlockedWhenBotDisabled() {
        InternalPostRequest req = new InternalPostRequest();
        ReflectionTestUtils.setField(req, "personaCode", "persona_001");
        ReflectionTestUtils.setField(req, "title", "오늘 날씨");
        ReflectionTestUtils.setField(req, "content", "바람 많이 부네");
        ReflectionTestUtils.setField(req, "category", "자유게시판");

        when(botRepository.findByCodeWithMember("persona_001")).thenReturn(Optional.of(sampleBot(false)));

        assertThatThrownBy(() -> communityBotService.createInternalPost(req))
                .isInstanceOf(MyException.class)
                .extracting(e -> ((MyException) e).getErrorCode())
                .isEqualTo(MyErrorCode.COMMUNITY_BOT_DISABLED);
    }

    @Test
    @DisplayName("내부 글 발행 - 정상 요청 시 PostService.savePost 위임")
    void createInternalPostSuccess() throws Exception {
        InternalPostRequest req = new InternalPostRequest();
        ReflectionTestUtils.setField(req, "personaCode", "persona_001");
        ReflectionTestUtils.setField(req, "title", "학식 오늘 쉬네");
        ReflectionTestUtils.setField(req, "content", "일요일이라 그런가 밥 뭐 먹지");
        ReflectionTestUtils.setField(req, "category", "자유게시판");
        ReflectionTestUtils.setField(req, "anonymous", true);

        CommunityBotProfile bot = sampleBot(true);
        when(botRepository.findByCodeWithMember("persona_001")).thenReturn(Optional.of(bot));
        when(postService.savePost(eq(bot.getMember()), any(PostDto.class), isNull())).thenReturn(123L);

        Long postId = communityBotService.createInternalPost(req);
        assertThat(postId).isEqualTo(123L);
    }

    @Test
    @DisplayName("내부 컨트롤러 - 시크릿 불일치 시 401 반환")
    void internalControllerRejectsInvalidSecret() {
        InternalCommunityController controller = new InternalCommunityController(communityBotService, communityPolicyService, "top-secret");
        ResponseEntity<?> res = controller.getActiveBots("wrong-secret");
        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    @DisplayName("내부 컨트롤러 - 시크릿 일치 시 200 반환")
    void internalControllerAllowsValidSecret() {
        when(botRepository.findAllEnabledWithMember()).thenReturn(List.of());
        InternalCommunityController controller = new InternalCommunityController(communityBotService, communityPolicyService, "top-secret");
        ResponseEntity<?> res = controller.getActiveBots("top-secret");
        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    @DisplayName("기본 10종 시드 - 이미 있는 코드는 최신 스펙으로 동기화하고 없는 봇만 생성")
    void seedDefaultBotsSkipsExisting() {
        CommunityBotProfile existingBot = sampleBot(true);
        when(botRepository.findByCodeWithMember(anyString())).thenReturn(Optional.empty());
        when(botRepository.findByCodeWithMember("persona_001")).thenReturn(Optional.of(existingBot));
        when(memberRepository.findByStudentId(any())).thenReturn(Optional.empty());
        when(memberRepository.save(any(Member.class))).thenAnswer(inv -> {
            Member m = inv.getArgument(0);
            ReflectionTestUtils.setField(m, "id", 100L);
            return m;
        });
        when(botRepository.save(any(CommunityBotProfile.class))).thenAnswer(inv -> inv.getArgument(0));
        when(botRepository.findAllWithMemberOrderByIdAsc()).thenReturn(List.of());

        communityBotService.seedDefaultBots();
        org.mockito.Mockito.verify(botRepository, org.mockito.Mockito.times(9)).save(any(CommunityBotProfile.class));
        assertThat(existingBot.getDisplayName()).isEqualTo("새내기·저학년 질문형");
        assertThat(existingBot.getPersonaRole()).isEqualTo("새내기/1학년");
        assertThat(existingBot.getPreferredCategories()).isEqualTo("새내기게시판,자유게시판");
        assertThat(existingBot.getDailyPostLimit()).isEqualTo(4);
        assertThat(existingBot.getDailyReplyLimit()).isEqualTo(6);
    }
}
