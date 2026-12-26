package kr.inuappcenterportal.inuportal.domain.category.config;

import kr.inuappcenterportal.inuportal.domain.category.enums.CategoryType;
import kr.inuappcenterportal.inuportal.domain.category.model.Category;
import kr.inuappcenterportal.inuportal.domain.category.repository.CategoryRepository;
import kr.inuappcenterportal.inuportal.domain.communitybot.model.CommunityBotProfile;
import kr.inuappcenterportal.inuportal.domain.communitybot.repository.CommunityBotProfileRepository;
import kr.inuappcenterportal.inuportal.domain.post.repository.PostRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 기존 INTIP 팁 게시판 카테고리(수강신청, 장학금, 학산도서관)를 정보게시판으로 이관하고
 * 커뮤니티 4개 게시판(자유게시판, 정보게시판, 기숙사, 새내기게시판)을 멱등 보장한다.
 */
@Slf4j
@Component
@Profile("!test")
@RequiredArgsConstructor
public class CommunityCategoryMigration implements ApplicationRunner {

    private static final List<String> TARGET_CATEGORIES = List.of("자유게시판", "정보게시판", "기숙사", "새내기게시판");
    private static final List<String> LEGACY_CATEGORIES = List.of("수강신청", "장학금", "학산도서관");
    private static final String MERGE_TARGET = "정보게시판";

    private final CategoryRepository categoryRepository;
    private final PostRepository postRepository;
    private final CommunityBotProfileRepository communityBotProfileRepository;

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        try {
            int created = 0;
            for (String name : TARGET_CATEGORIES) {
                if (!categoryRepository.existsByCategoryAndType(name, CategoryType.POST)) {
                    categoryRepository.save(Category.builder()
                            .category(name)
                            .type(CategoryType.POST)
                            .build());
                    created++;
                }
            }

            int migratedPosts = postRepository.migrateCategories(LEGACY_CATEGORIES, MERGE_TARGET);

            List<Category> legacyRows = categoryRepository.findAllByType(CategoryType.POST).stream()
                    .filter(c -> LEGACY_CATEGORIES.contains(c.getCategory()))
                    .toList();
            if (!legacyRows.isEmpty()) {
                categoryRepository.deleteAll(legacyRows);
            }

            int updatedBots = 0;
            List<CommunityBotProfile> bots = communityBotProfileRepository.findAll();
            for (CommunityBotProfile bot : bots) {
                String current = bot.getPreferredCategories();
                if (current == null || current.isBlank()) {
                    continue;
                }
                Set<String> mapped = Arrays.stream(current.split(","))
                        .map(String::trim)
                        .filter(s -> !s.isEmpty())
                        .map(s -> LEGACY_CATEGORIES.contains(s) ? MERGE_TARGET : s)
                        .collect(Collectors.toCollection(LinkedHashSet::new));
                String joined = String.join(",", mapped);
                if (!joined.equals(current)) {
                    bot.update(null, null, null, joined, null, null, null, null);
                    updatedBots++;
                }
            }

            if (created > 0 || migratedPosts > 0 || !legacyRows.isEmpty() || updatedBots > 0) {
                log.info("community_category_migration created={} migratedPosts={} deletedLegacy={} updatedBots={}",
                        created, migratedPosts, legacyRows.size(), updatedBots);
            }
        } catch (Exception e) {
            log.warn("community_category_migration skipped error={}", e.getMessage());
        }
    }
}
