package kr.inuappcenterportal.inuportal.domain.chat.domain;

import jakarta.persistence.*;
import kr.inuappcenterportal.inuportal.domain.chat.enums.AutoJoinTargetType;
import kr.inuappcenterportal.inuportal.domain.department.enums.College;
import kr.inuappcenterportal.inuportal.domain.department.enums.Department;
import kr.inuappcenterportal.inuportal.domain.member.enums.MemberType;
import kr.inuappcenterportal.inuportal.domain.member.model.Member;
import kr.inuappcenterportal.inuportal.global.model.BaseTimeEntity;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(
        name = "chat_room_auto_join_rule",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_chat_room_auto_join_rule_room",
                columnNames = {"chat_room_id"}
        ),
        indexes = @Index(
                name = "idx_chat_room_auto_join_enabled_target",
                columnList = "auto_join_enabled, target_type, target_value"
        )
)
public class ChatRoomAutoJoinRule extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "chat_room_id", nullable = false)
    private ChatRoom chatRoom;

    @Enumerated(EnumType.STRING)
    @Column(name = "target_type", nullable = false, length = 30)
    private AutoJoinTargetType targetType;

    @Column(name = "target_value", length = 64)
    private String targetValue;

    @Column(name = "target_admission_year", length = 10)
    private String targetAdmissionYear;

    @Column(name = "auto_join_enabled", nullable = false)
    private boolean autoJoinEnabled;

    @Column(name = "discoverable", nullable = false)
    private boolean discoverable;

    @Column(name = "starts_at")
    private LocalDateTime startsAt;

    @Column(name = "ends_at")
    private LocalDateTime endsAt;

    @Builder
    public ChatRoomAutoJoinRule(ChatRoom chatRoom,
                                AutoJoinTargetType targetType,
                                String targetValue,
                                String targetAdmissionYear,
                                boolean autoJoinEnabled,
                                boolean discoverable,
                                LocalDateTime startsAt,
                                LocalDateTime endsAt) {
        this.chatRoom = chatRoom;
        this.targetType = targetType;
        this.targetValue = (targetValue != null && !targetValue.isBlank()) ? targetValue.trim() : null;
        this.targetAdmissionYear = (targetAdmissionYear != null && !targetAdmissionYear.isBlank())
                ? targetAdmissionYear.trim()
                : null;
        this.autoJoinEnabled = autoJoinEnabled;
        this.discoverable = discoverable;
        this.startsAt = startsAt;
        this.endsAt = endsAt;
    }

    public boolean isActiveAt(LocalDateTime now) {
        if (!this.autoJoinEnabled) {
            return false;
        }
        if (this.startsAt != null && now.isBefore(this.startsAt)) {
            return false;
        }
        return this.endsAt == null || !now.isAfter(this.endsAt);
    }

    public void setAutoJoinEnabled(boolean autoJoinEnabled) {
        this.autoJoinEnabled = autoJoinEnabled;
    }

    public boolean toggleAutoJoinEnabled() {
        this.autoJoinEnabled = !this.autoJoinEnabled;
        return this.autoJoinEnabled;
    }

    public boolean matchesMember(Member member) {
        if (member == null || member.isWithdrawn() || !member.isIntipMember()) {
            return false;
        }
        boolean baseMatched = switch (this.targetType) {
            case ALL -> true;
            case FRESHMAN -> member.getMemberType() == MemberType.FRESHMAN;
            case ADMISSION_YEAR -> matchesAdmissionYear(member, this.targetValue);
            case SCHOOL_DEPARTMENT -> {
                if (this.targetValue == null || member.getSchoolDepartment() == null) {
                    yield false;
                }
                yield this.targetValue.equals(member.getSchoolDepartment().getCode());
            }
            case COLLEGE -> {
                if (this.targetValue == null) {
                    yield false;
                }
                Department resolvedDept = member.getSchoolDepartment() != null
                        ? member.getSchoolDepartment().getResolvedNoticeDepartment()
                        : member.getDepartment();
                if (resolvedDept == null || resolvedDept.getCollegeName() == null) {
                    yield false;
                }
                College college = resolvedDept.getCollegeName();
                yield this.targetValue.equals(college.name())
                        || this.targetValue.equals(college.getCollegeCode());
            }
        };
        if (!baseMatched) {
            return false;
        }
        if (this.targetAdmissionYear != null
                && this.targetType != AutoJoinTargetType.ADMISSION_YEAR
                && this.targetType != AutoJoinTargetType.FRESHMAN) {
            return matchesAdmissionYear(member, this.targetAdmissionYear);
        }
        return true;
    }

    private boolean matchesAdmissionYear(Member member, String year) {
        if (year == null || year.isBlank()) {
            return false;
        }
        if (member.getMemberType() == MemberType.FRESHMAN) {
            return member.getFreshmanExpiresAt() != null
                    && year.equals(String.valueOf(member.getFreshmanExpiresAt().getYear()));
        }
        return member.getStudentId() != null
                && member.getStudentId().length() >= 4
                && member.getStudentId().startsWith(year);
    }
}
