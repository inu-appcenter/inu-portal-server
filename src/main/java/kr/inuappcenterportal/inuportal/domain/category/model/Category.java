package kr.inuappcenterportal.inuportal.domain.category.model;

import jakarta.persistence.*;
import kr.inuappcenterportal.inuportal.domain.category.enums.CategoryType;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name="category")
public class Category {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String category;

    @Enumerated(EnumType.STRING)
    private CategoryType type;

    @Column(name = "bot_post_enabled", nullable = false)
    private boolean botPostEnabled = false;

    @Column(name = "ai_post_enabled", nullable = false)
    private boolean aiPostEnabled = false;

    @Column(name = "bot_guide", length = 120)
    private String botGuide;

    @Builder
    public Category(String category, CategoryType type, Boolean botPostEnabled, Boolean aiPostEnabled, String botGuide){
        this.category = category;
        this.type = type;
        this.botPostEnabled = Boolean.TRUE.equals(botPostEnabled);
        this.aiPostEnabled = Boolean.TRUE.equals(aiPostEnabled);
        this.botGuide = normalizeGuide(botGuide);
    }

    public void changeName(String category){
        this.category = category;
    }

    public void updateBotPolicy(Boolean botPostEnabled, Boolean aiPostEnabled, String botGuide) {
        if (botPostEnabled != null) {
            this.botPostEnabled = botPostEnabled;
        }
        if (aiPostEnabled != null) {
            this.aiPostEnabled = aiPostEnabled;
        }
        if (botGuide != null) {
            this.botGuide = normalizeGuide(botGuide);
        }
    }

    private static String normalizeGuide(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed.length() > 120 ? trimmed.substring(0, 120) : trimmed;
    }
}
