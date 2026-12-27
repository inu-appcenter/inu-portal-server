package kr.inuappcenterportal.inuportal.domain.category.service;

import kr.inuappcenterportal.inuportal.domain.category.dto.AdminCategoryDtos.AdminCategoryResponse;
import kr.inuappcenterportal.inuportal.domain.category.dto.AdminCategoryDtos.UpdateCategoryBotPolicyRequest;
import kr.inuappcenterportal.inuportal.domain.category.enums.CategoryType;
import kr.inuappcenterportal.inuportal.domain.category.model.Category;
import kr.inuappcenterportal.inuportal.domain.category.repository.CategoryRepository;
import kr.inuappcenterportal.inuportal.domain.communitybot.model.CommunityBotProfile;
import kr.inuappcenterportal.inuportal.domain.communitybot.repository.CommunityBotProfileRepository;
import kr.inuappcenterportal.inuportal.domain.communitybot.service.CommunityPolicyService;
import kr.inuappcenterportal.inuportal.domain.post.repository.PostRepository;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyErrorCode;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AdminCategoryService {

    private static final String DEFAULT_FALLBACK_CATEGORY = "자유게시판";

    private final CategoryRepository categoryRepository;
    private final PostRepository postRepository;
    private final CommunityBotProfileRepository communityBotProfileRepository;
    private final CommunityPolicyService communityPolicyService;

    public List<AdminCategoryResponse> listPostCategories() {
        return categoryRepository.findAllByType(CategoryType.POST).stream()
                .map(c -> toResponse(c, postRepository.countByCategoryAndIsDeletedFalse(c.getCategory())))
                .toList();
    }

    @Transactional
    public AdminCategoryResponse createPostCategory(String rawName) {
        return createPostCategory(rawName, null, null, null);
    }

    @Transactional
    public AdminCategoryResponse createPostCategory(
            String rawName,
            Boolean botPostEnabled,
            Boolean aiPostEnabled,
            String botGuide
    ) {
        String name = normalizeName(rawName);
        if (categoryRepository.existsByCategoryAndType(name, CategoryType.POST)) {
            throw new MyException(MyErrorCode.USER_DUPLICATE_CATEGORY);
        }
        Category saved = categoryRepository.save(Category.builder()
                .category(name)
                .type(CategoryType.POST)
                .botPostEnabled(Boolean.TRUE.equals(botPostEnabled))
                .aiPostEnabled(Boolean.TRUE.equals(aiPostEnabled))
                .botGuide(botGuide)
                .build());
        log.info("admin_category_created id={} name={} botPost={} aiPost={}",
                saved.getId(), name, saved.isBotPostEnabled(), saved.isAiPostEnabled());
        return toResponse(saved, 0L);
    }

    @Transactional
    public AdminCategoryResponse renamePostCategory(Long id, String rawNewName) {
        return renamePostCategory(id, rawNewName, null, null, null);
    }

    @Transactional
    public AdminCategoryResponse renamePostCategory(
            Long id,
            String rawNewName,
            Boolean botPostEnabled,
            Boolean aiPostEnabled,
            String botGuide
    ) {
        Category category = requirePostCategory(id);
        String oldName = category.getCategory();
        String newName = normalizeName(rawNewName);

        category.updateBotPolicy(botPostEnabled, aiPostEnabled, botGuide);

        if (oldName.equals(newName)) {
            return toResponse(category, postRepository.countByCategoryAndIsDeletedFalse(oldName));
        }
        if (categoryRepository.existsByCategoryAndType(newName, CategoryType.POST)) {
            throw new MyException(MyErrorCode.USER_DUPLICATE_CATEGORY);
        }

        category.changeName(newName);
        int migrated = postRepository.migrateCategories(List.of(oldName), newName);
        replaceBotPreferredCategory(oldName, newName);
        communityPolicyService.replaceRoundupBoardCategory(oldName, newName);
        long postCount = postRepository.countByCategoryAndIsDeletedFalse(newName);
        log.info("admin_category_renamed id={} from={} to={} migratedPosts={}", id, oldName, newName, migrated);
        return toResponse(category, postCount);
    }

    @Transactional
    public AdminCategoryResponse updateBotPolicy(Long id, UpdateCategoryBotPolicyRequest request) {
        Category category = requirePostCategory(id);
        category.updateBotPolicy(request.getBotPostEnabled(), request.getAiPostEnabled(), request.getBotGuide());
        long postCount = postRepository.countByCategoryAndIsDeletedFalse(category.getCategory());
        log.info("admin_category_bot_policy_updated id={} name={} botPost={} aiPost={}",
                id, category.getCategory(), category.isBotPostEnabled(), category.isAiPostEnabled());
        return toResponse(category, postCount);
    }

    @Transactional
    public void deletePostCategory(Long id, String rawMigrateTo) {
        Category category = requirePostCategory(id);
        String oldName = category.getCategory();
        long postCount = postRepository.countByCategoryAndIsDeletedFalse(oldName);

        String replacement = DEFAULT_FALLBACK_CATEGORY;
        if (postCount > 0) {
            if (rawMigrateTo == null || rawMigrateTo.isBlank()) {
                throw new MyException(MyErrorCode.INVALID_INPUT);
            }
            String migrateTo = rawMigrateTo.trim();
            if (migrateTo.equals(oldName) || !categoryRepository.existsByCategoryAndType(migrateTo, CategoryType.POST)) {
                throw new MyException(MyErrorCode.INVALID_INPUT);
            }
            int migrated = postRepository.migrateCategories(List.of(oldName), migrateTo);
            replacement = migrateTo;
            log.info("admin_category_posts_migrated from={} to={} count={}", oldName, migrateTo, migrated);
        } else if (rawMigrateTo != null && !rawMigrateTo.isBlank()) {
            String candidate = rawMigrateTo.trim();
            if (!candidate.equals(oldName) && categoryRepository.existsByCategoryAndType(candidate, CategoryType.POST)) {
                replacement = candidate;
            }
        }

        categoryRepository.delete(category);
        replaceBotPreferredCategory(oldName, replacement);
        communityPolicyService.replaceRoundupBoardCategory(oldName, replacement);
        log.info("admin_category_deleted id={} name={} replacement={}", id, oldName, replacement);
    }

    private AdminCategoryResponse toResponse(Category c, long postCount) {
        return new AdminCategoryResponse(
                c.getId(),
                c.getCategory(),
                postCount,
                c.isBotPostEnabled(),
                c.isAiPostEnabled(),
                c.getBotGuide()
        );
    }

    private Category requirePostCategory(Long id) {
        Category category = categoryRepository.findById(id)
                .orElseThrow(() -> new MyException(MyErrorCode.CATEGORY_NOT_FOUND));
        if (category.getType() != CategoryType.POST) {
            throw new MyException(MyErrorCode.CATEGORY_NOT_FOUND);
        }
        return category;
    }

    private String normalizeName(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new MyException(MyErrorCode.INVALID_INPUT);
        }
        return raw.trim();
    }

    private void replaceBotPreferredCategory(String oldName, String newName) {
        List<CommunityBotProfile> bots = communityBotProfileRepository.findAll();
        for (CommunityBotProfile bot : bots) {
            String current = bot.getPreferredCategories();
            if (current == null || current.isBlank()) {
                continue;
            }
            Set<String> updated = Arrays.stream(current.split(","))
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .map(s -> s.equals(oldName) ? newName : s)
                    .collect(Collectors.toCollection(LinkedHashSet::new));
            String joined = String.join(",", updated);
            if (!joined.equals(current)) {
                bot.update(null, null, null, joined, null, null, null, null);
            }
        }
    }
}
