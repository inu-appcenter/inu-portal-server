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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminCategoryServiceTest {

    @Mock
    private CategoryRepository categoryRepository;
    @Mock
    private PostRepository postRepository;
    @Mock
    private CommunityBotProfileRepository communityBotProfileRepository;
    @Mock
    private CommunityPolicyService communityPolicyService;

    @InjectMocks
    private AdminCategoryService adminCategoryService;

    @Test
    void createPostCategory_createsWithPostType() {
        when(categoryRepository.existsByCategoryAndType("새내기게시판", CategoryType.POST)).thenReturn(false);
        Category saved = Category.builder().category("새내기게시판").type(CategoryType.POST).build();
        ReflectionTestUtils.setField(saved, "id", 10L);
        when(categoryRepository.save(any(Category.class))).thenReturn(saved);

        AdminCategoryResponse res = adminCategoryService.createPostCategory("  새내기게시판  ");

        assertThat(res.getId()).isEqualTo(10L);
        assertThat(res.getName()).isEqualTo("새내기게시판");
        assertThat(res.getPostCount()).isZero();
        assertThat(res.isBotPostEnabled()).isFalse();
        assertThat(res.isAiPostEnabled()).isFalse();
    }

    @Test
    void updateBotPolicy_updatesFlagsAndGuide() {
        Category cat = Category.builder().category("자유게시판").type(CategoryType.POST).build();
        ReflectionTestUtils.setField(cat, "id", 1L);
        when(categoryRepository.findById(1L)).thenReturn(Optional.of(cat));
        when(postRepository.countByCategoryAndIsDeletedFalse("자유게시판")).thenReturn(12L);

        AdminCategoryResponse res = adminCategoryService.updateBotPolicy(
                1L, new UpdateCategoryBotPolicyRequest(true, false, "  일상 잡담  ")
        );

        assertThat(res.isBotPostEnabled()).isTrue();
        assertThat(res.isAiPostEnabled()).isFalse();
        assertThat(res.getBotGuide()).isEqualTo("일상 잡담");
    }

    @Test
    void renamePostCategory_migratesPostsAndBotPreferences() {
        Category cat = Category.builder().category("학산도서관").type(CategoryType.POST).build();
        ReflectionTestUtils.setField(cat, "id", 3L);
        CommunityBotProfile bot = CommunityBotProfile.builder()
                .code("persona_004")
                .displayName("공부형")
                .personaRole("학생")
                .tonePrompt("담백")
                .preferredCategories("학산도서관,자유게시판")
                .build();

        when(categoryRepository.findById(3L)).thenReturn(Optional.of(cat));
        when(categoryRepository.existsByCategoryAndType("정보게시판", CategoryType.POST)).thenReturn(false);
        when(postRepository.migrateCategories(List.of("학산도서관"), "정보게시판")).thenReturn(5);
        when(communityBotProfileRepository.findAll()).thenReturn(List.of(bot));
        when(postRepository.countByCategoryAndIsDeletedFalse("정보게시판")).thenReturn(5L);

        AdminCategoryResponse res = adminCategoryService.renamePostCategory(3L, "정보게시판");

        assertThat(res.getName()).isEqualTo("정보게시판");
        assertThat(res.getPostCount()).isEqualTo(5L);
        assertThat(bot.getPreferredCategories()).isEqualTo("정보게시판,자유게시판");
        verify(communityPolicyService).replaceRoundupBoardCategory("학산도서관", "정보게시판");
    }

    @Test
    void deletePostCategory_requiresMigrateToWhenPostsExist() {
        Category cat = Category.builder().category("수강신청").type(CategoryType.POST).build();
        ReflectionTestUtils.setField(cat, "id", 2L);

        when(categoryRepository.findById(2L)).thenReturn(Optional.of(cat));
        when(postRepository.countByCategoryAndIsDeletedFalse("수강신청")).thenReturn(3L);

        assertThatThrownBy(() -> adminCategoryService.deletePostCategory(2L, null))
                .isInstanceOf(MyException.class)
                .hasFieldOrPropertyWithValue("errorCode", MyErrorCode.INVALID_INPUT);
    }

    @Test
    void deletePostCategory_migratesAndDeletesWhenTargetValid() {
        Category cat = Category.builder().category("수강신청").type(CategoryType.POST).build();
        ReflectionTestUtils.setField(cat, "id", 2L);
        CommunityBotProfile bot = CommunityBotProfile.builder()
                .code("persona_005")
                .displayName("복학생")
                .personaRole("고학년")
                .tonePrompt("차분")
                .preferredCategories("수강신청,정보게시판")
                .build();

        when(categoryRepository.findById(2L)).thenReturn(Optional.of(cat));
        when(postRepository.countByCategoryAndIsDeletedFalse("수강신청")).thenReturn(3L);
        when(categoryRepository.existsByCategoryAndType("정보게시판", CategoryType.POST)).thenReturn(true);
        when(communityBotProfileRepository.findAll()).thenReturn(List.of(bot));

        adminCategoryService.deletePostCategory(2L, "정보게시판");

        verify(postRepository).migrateCategories(List.of("수강신청"), "정보게시판");
        verify(categoryRepository).delete(cat);
        assertThat(bot.getPreferredCategories()).isEqualTo("정보게시판");
        verify(communityPolicyService).replaceRoundupBoardCategory("수강신청", "정보게시판");
    }
}
