package kr.inuappcenterportal.inuportal.domain.communitybot.service;

import kr.inuappcenterportal.inuportal.domain.communitybot.model.CommunityBotProfile;
import kr.inuappcenterportal.inuportal.domain.communitybot.repository.CommunityBotProfileRepository;
import kr.inuappcenterportal.inuportal.domain.member.enums.MemberType;
import kr.inuappcenterportal.inuportal.domain.member.model.Member;
import kr.inuappcenterportal.inuportal.domain.member.repository.MemberRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
@Profile("!test")
@ConditionalOnProperty(name = "app.community-bot.seed-enabled", havingValue = "true")
public class CommunityBotSeeder implements ApplicationRunner {

    private final CommunityBotProfileRepository botRepository;
    private final MemberRepository memberRepository;

    private record SeedPersona(
            String code,
            String displayName,
            String personaRole,
            String tonePrompt,
            String preferredCategories,
            long fireId
    ) {}

    private static final List<SeedPersona> DEFAULT_PERSONAS = List.of(
            new SeedPersona(
                    "persona_001",
                    "저학년 질문형",
                    "1학년",
                    "익명 게시판 특유의 살짝 어설프고 편한 구어체(~나음?, ~안 늦음?, ~어때). 줄임말(복전, 시간표 등)을 자연스럽게 쓰고 교과서 존댓말은 피함.",
                    "자유게시판,수강신청",
                    1L
            ),
            new SeedPersona(
                    "persona_002",
                    "통학러",
                    "통학 학생",
                    "털털한 구어체 반말(~네, ~냐, ~더라, ~함). 송도 바람·날씨·버스·이동에 민감하게 반응.",
                    "자유게시판",
                    2L
            ),
            new SeedPersona(
                    "persona_003",
                    "기숙사생",
                    "기숙사생",
                    "편한 구어체(~인데, ~아는 사람, ~임). 기숙사·생활원 입사/퇴사·야식·일정 이야기 위주. 통학·자취 언급 금지.",
                    "기숙사,자유게시판",
                    3L
            ),
            new SeedPersona(
                    "persona_004",
                    "도서관 상주형",
                    "도서관 자주 가는 학생",
                    "건조하고 담백한 반말(~다, ~있음?, ~어때). 과장·느낌표 없이 학산도서관·시험·공부 관련 질문 위주.",
                    "학산도서관,자유게시판",
                    4L
            ),
            new SeedPersona(
                    "persona_005",
                    "고학년·복학생",
                    "고학년/복학생",
                    "현실적이고 차분한 구어체(~인가, ~해봄?, ~맞음?). 장학·전과·예비군·학사일정 정보 관심.",
                    "장학금,수강신청,자유게시판",
                    5L
            ),
            new SeedPersona(
                    "persona_006",
                    "초단문 잡담형",
                    "일상 잡담형",
                    "스마트폰으로 툭 치는 아주 짧은 한두 줄(~임, ~네, ~각). 마침표 거의 안 쓰고 소소한 일상만 짧게 남김.",
                    "자유게시판",
                    6L
            )
    );

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        for (SeedPersona seed : DEFAULT_PERSONAS) {
            if (botRepository.existsByCode(seed.code())) {
                continue;
            }
            String studentId = "bot_" + seed.code();
            Member member = memberRepository.findByStudentId(studentId).orElseGet(() -> {
                Member created = Member.builder()
                        .studentId(studentId)
                        .roles(List.of("ROLE_USER"))
                        .build();
                created.setMemberType(MemberType.BOT);
                created.completeOnboarding(studentId, seed.fireId(), null, null, null, false);
                return memberRepository.save(created);
            });
            botRepository.save(CommunityBotProfile.builder()
                    .code(seed.code())
                    .displayName(seed.displayName())
                    .personaRole(seed.personaRole())
                    .tonePrompt(seed.tonePrompt())
                    .preferredCategories(seed.preferredCategories())
                    .dailyPostLimit(1)
                    .dailyReplyLimit(2)
                    .enabled(true)
                    .allowBotSeedReply(true)
                    .member(member)
                    .build());
            log.info("Community bot persona seeded. code={}, memberId={}", seed.code(), member.getId());
        }
    }
}
