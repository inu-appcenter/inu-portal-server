package kr.inuappcenterportal.inuportal.domain.member.model;

import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatNotificationMode;
import kr.inuappcenterportal.inuportal.domain.member.enums.MemberType;
import kr.inuappcenterportal.inuportal.domain.member.enums.RealNameSource;
import kr.inuappcenterportal.inuportal.domain.member.enums.SignupSource;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import kr.inuappcenterportal.inuportal.domain.folder.model.Folder;
import kr.inuappcenterportal.inuportal.domain.department.enums.Department;
import kr.inuappcenterportal.inuportal.domain.department.model.SchoolDepartment;
import kr.inuappcenterportal.inuportal.domain.post.model.Post;
import kr.inuappcenterportal.inuportal.domain.postLike.model.PostLike;
import kr.inuappcenterportal.inuportal.domain.reply.model.Reply;
import kr.inuappcenterportal.inuportal.domain.scrap.model.Scrap;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.time.LocalDateTime;
import java.util.stream.Collectors;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "member")
public class Member implements UserDetails {

    public static final String WITHDRAWN_NICKNAME = "탈퇴한 사용자";
    private static final String WITHDRAWN_STUDENT_ID_PREFIX = "withdrawn_";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, name = "student_id")
    private String studentId;

    @Enumerated(EnumType.STRING)
    @Column(name = "member_type", nullable = false, length = 20)
    private MemberType memberType = MemberType.STUDENT;

    @Enumerated(EnumType.STRING)
    @Column(name = "signup_source", nullable = false, length = 20)
    private SignupSource signupSource = SignupSource.INTIP;

    @Column(name = "intip_joined_at")
    private LocalDateTime intipJoinedAt;

    @Column(name = "onboarding_completed", nullable = false)
    private Boolean onboardingCompleted = false;

    @Column(name = "is_academic_verified", nullable = false)
    private Boolean isAcademicVerified = false;

    @Column(name = "exam_no", length = 30)
    private String examNo;

    @Column(name = "freshman_verify_hash", length = 64)
    private String freshmanVerifyHash;

    @Column(name = "freshman_expires_at")
    private LocalDateTime freshmanExpiresAt;

    @Column(nullable = false)
    private String nickname;

    // 실명. 시간 맞추기 등에서 표시 이름으로 쓴다. 없으면 닉네임을 쓴다.
    @Column(name = "real_name", length = 30)
    private String realName;

    @Enumerated(EnumType.STRING)
    @Column(name = "real_name_source", length = 20)
    private RealNameSource realNameSource;

    @Column(name = "real_name_edit_count", nullable = false, columnDefinition = "int default 0")
    private Integer realNameEditCount = 0;

    @Enumerated(EnumType.STRING)
    private Department department;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "school_department_id")
    private SchoolDepartment schoolDepartment;

    @Column(name = "fire_id")
    private Long fireId;

    @Column(name = "terms_agreed")
    private Boolean termsAgreed;

    @Column(name = "joined_at", updatable = false)
    private LocalDateTime joinedAt;

    @Column(name = "profile_modified_at")
    private LocalDateTime profileModifiedAt;

    @Column(name = "last_seen_at")
    private LocalDateTime lastSeenAt;

    @Column(name = "chat_push_enabled")
    private Boolean chatPushEnabled = true;

    @Enumerated(EnumType.STRING)
    @Column(name = "chat_notification_mode", length = 16)
    private ChatNotificationMode chatNotificationMode;

    @Column(name = "nearby_visibility")
    private Boolean nearbyVisibility = false;

    @Column(name = "latitude")
    private Double latitude;

    @Column(name = "longitude")
    private Double longitude;

    @Column(name = "location_updated_at")
    private LocalDateTime locationUpdatedAt;

    // 탈퇴 일시. 값이 있으면 탈퇴한 회원이다. 게시글·댓글의 FK를 지키려고 레코드는 남기고 개인정보만 지운다.
    @Column(name = "deleted_at")
    private LocalDateTime deletedAt;

    @OneToMany(mappedBy = "member", fetch = FetchType.LAZY, cascade = jakarta.persistence.CascadeType.ALL)
    private List<Scrap> scraps;

    @OneToMany(mappedBy = "member", fetch = FetchType.LAZY, cascade = jakarta.persistence.CascadeType.ALL)
    private List<Folder> folders;

    @OneToMany(mappedBy = "member", fetch = FetchType.LAZY, cascade = jakarta.persistence.CascadeType.PERSIST)
    private List<PostLike> postLikes;

    @OneToMany(mappedBy = "member", fetch = FetchType.LAZY, cascade = jakarta.persistence.CascadeType.PERSIST)
    private List<Post> posts;

    @OneToMany(mappedBy = "member", fetch = FetchType.LAZY, cascade = jakarta.persistence.CascadeType.PERSIST)
    private List<Reply> replies;

    @Builder
    public Member(String studentId, List<String> roles) {
        this.studentId = studentId;
        this.nickname = studentId;
        this.roles = roles;
        this.fireId = 1L;
        this.termsAgreed = false;
        this.nearbyVisibility = false;
    }

    public void updateNicknameAndFire(String nickname, Long fireId) {
        this.nickname = nickname;
        this.fireId = fireId;
        touchProfileModifiedAt();
    }

    public void updateNickName(String nickname) {
        this.nickname = nickname;
        touchProfileModifiedAt();
    }

    public void updateRealName(String realName, RealNameSource realNameSource) {
        this.realName = realName;
        this.realNameSource = realNameSource;
        touchProfileModifiedAt();
    }

    public void clearRealName() {
        this.realName = null;
        this.realNameSource = null;
        touchProfileModifiedAt();
    }

    public int getRealNameEditCountValue() {
        return this.realNameEditCount == null ? 0 : this.realNameEditCount;
    }

    public void incrementRealNameEditCount() {
        this.realNameEditCount = getRealNameEditCountValue() + 1;
    }

    public boolean isPortalVerifiedRealName() {
        return Boolean.TRUE.equals(this.isAcademicVerified)
                && this.realNameSource == RealNameSource.PORTAL_SCRAPE
                && this.realName != null
                && !this.realName.isBlank();
    }

    public boolean canEditRealName() {
        if (isPortalVerifiedRealName()) {
            return false;
        }
        if (this.realName != null && !this.realName.isBlank() && getRealNameEditCountValue() >= 1) {
            return false;
        }
        return true;
    }

    // 표시 이름: 실명이 있으면 실명, 없으면 닉네임
    public String getDisplayName() {
        return this.realName != null ? this.realName : this.nickname;
    }

    // 통합 학과명: 신형 schoolDepartment 우선, 없으면 구형 department 폴백
    public String getResolvedDepartmentName() {
        if (this.schoolDepartment != null && this.schoolDepartment.getName() != null && !this.schoolDepartment.getName().isBlank()) {
            return this.schoolDepartment.getName();
        }
        return this.department != null ? this.department.getDepartmentName() : null;
    }

    // 닉네임이 가입 때 정해진 학번 그대로이고 실명도 없으면, 앱이 이름 설정 화면으로 한 번 보낸다.
    public boolean needsRealName() {
        return this.realName == null && this.nickname != null && this.nickname.equals(this.studentId);
    }

    public void updateFire(Long fireId) {
        this.fireId = fireId;
        touchProfileModifiedAt();
    }

    public void updateDepartment(Department department) {
        this.department = department;
        touchProfileModifiedAt();
    }

    public void updateSchoolDepartment(SchoolDepartment schoolDepartment) {
        this.schoolDepartment = schoolDepartment;
        touchProfileModifiedAt();
    }

    public void agreeTerms() {
        this.termsAgreed = true;
        if (this.intipJoinedAt == null) {
            this.intipJoinedAt = LocalDateTime.now();
        }
        touchProfileModifiedAt();
    }

    public void updateRoles(List<String> roles) {
        this.roles = new ArrayList<>(roles);
    }

    public void updateLastSeenAt() {
        this.lastSeenAt = LocalDateTime.now();
    }

    public boolean shouldUpdateLastSeenAt(LocalDateTime now, long thresholdMinutes) {
        if (this.lastSeenAt == null) {
            return true;
        }

        return !this.lastSeenAt.isAfter(now.minusMinutes(thresholdMinutes));
    }

    public ChatNotificationMode getResolvedChatNotificationMode() {
        if (this.chatNotificationMode != null) {
            return this.chatNotificationMode;
        }
        return Boolean.FALSE.equals(this.chatPushEnabled) ? ChatNotificationMode.OFF : ChatNotificationMode.NORMAL;
    }

    public void updateChatNotificationMode(ChatNotificationMode mode) {
        ChatNotificationMode resolved = mode != null ? mode : ChatNotificationMode.NORMAL;
        this.chatNotificationMode = resolved;
        this.chatPushEnabled = (resolved != ChatNotificationMode.OFF);
        touchProfileModifiedAt();
    }

    public void toggleChatPush() {
        if (this.chatPushEnabled == null) {
            this.chatPushEnabled = false; // 기본값이 true이므로 토글하면 false
        } else {
            this.chatPushEnabled = !this.chatPushEnabled;
        }
        this.chatNotificationMode = Boolean.TRUE.equals(this.chatPushEnabled)
                ? ChatNotificationMode.NORMAL
                : ChatNotificationMode.OFF;
        touchProfileModifiedAt();
    }

    public void setChatPushEnabled(Boolean chatPushEnabled) {
        this.chatPushEnabled = chatPushEnabled;
        this.chatNotificationMode = Boolean.FALSE.equals(chatPushEnabled)
                ? ChatNotificationMode.OFF
                : ChatNotificationMode.NORMAL;
        touchProfileModifiedAt();
    }

    public void updateNearbyVisibility(Boolean nearbyVisibility) {
        this.nearbyVisibility = Boolean.TRUE.equals(nearbyVisibility);
        touchProfileModifiedAt();
    }

    public void updateLocation(Double latitude, Double longitude) {
        this.latitude = latitude;
        this.longitude = longitude;
        this.locationUpdatedAt = LocalDateTime.now();
    }

    public boolean isWithdrawn() {
        return this.deletedAt != null;
    }

    // 회원탈퇴: 개인을 알아볼 수 있는 정보를 지우고 탈퇴 일시를 남긴다.
    // 닉네임을 바꿔 두면 게시글·댓글·채팅 등 닉네임을 보여주는 모든 곳에 '탈퇴한 사용자'로 나온다.
    // 학번은 null이 안 되므로 복원할 수 없는 값으로 바꾼다. 같은 학번으로 다시 로그인하면 새 계정이 만들어진다.
    public void withdraw(LocalDateTime now) {
        this.studentId = WITHDRAWN_STUDENT_ID_PREFIX + this.id;
        this.nickname = WITHDRAWN_NICKNAME;
        this.realName = null;
        this.realNameSource = null;
        this.realNameEditCount = 0;
        this.fireId = 1L;
        this.department = null;
        this.schoolDepartment = null;
        this.chatPushEnabled = false;
        this.chatNotificationMode = ChatNotificationMode.OFF;
        this.nearbyVisibility = false;
        this.latitude = null;
        this.longitude = null;
        this.locationUpdatedAt = null;
        this.examNo = null;
        this.freshmanVerifyHash = null;
        this.freshmanExpiresAt = null;
        this.roles = new ArrayList<>();
        this.deletedAt = now;
        this.profileModifiedAt = now;
    }

    public String getMaskedStudentId() {
        if (this.studentId == null || this.studentId.length() < 6) {
            return this.studentId;
        }
        return this.studentId.substring(0, 4) + "*".repeat(this.studentId.length() - 6) + this.studentId.substring(this.studentId.length() - 2);
    }

    public String resolveChatStudentId() {
        if (this.memberType == MemberType.FRESHMAN) {
            return this.freshmanExpiresAt != null ? String.valueOf(this.freshmanExpiresAt.getYear()) : null;
        }
        if (this.studentId != null && this.studentId.matches("^(19|20)\\d{2}.*")) {
            return getMaskedStudentId();
        }
        return null;
    }

    @PrePersist
    private void initializeTimestamps() {
        LocalDateTime now = LocalDateTime.now();
        this.joinedAt = now;
        this.profileModifiedAt = now;
        if (this.signupSource == null) {
            this.signupSource = SignupSource.INTIP;
        }
        if (this.signupSource != SignupSource.SUGANG && this.intipJoinedAt == null) {
            this.intipJoinedAt = now;
        }
    }

    private void touchProfileModifiedAt() {
        this.profileModifiedAt = LocalDateTime.now();
    }

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "member_roles")
    private List<String> roles;

    public List<String> getRoles() {
        if (this.roles == null) {
            return java.util.Collections.emptyList();
        }
        List<String> resolved = new java.util.ArrayList<>(this.roles);
        if (this.roles.contains("ROLE_USER_TEST") && !resolved.contains("ROLE_USER")) {
            resolved.add("ROLE_USER");
        }
        if (this.roles.contains("ROLE_ADMIN_TEST") && !resolved.contains("ROLE_ADMIN")) {
            resolved.add("ROLE_ADMIN");
        }
        return resolved;
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return this.getRoles().stream().map(SimpleGrantedAuthority::new).collect(Collectors.toList());
    }

    @Override
    public String getPassword() {
        return null;
    }

    @Override
    public String getUsername() {
        return this.id.toString();
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return true;
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @Override
    public boolean isEnabled() {
        return !isWithdrawn();
    }

    public void setMemberType(MemberType memberType) {
        this.memberType = memberType;
    }

    public void setSignupSource(SignupSource signupSource) {
        this.signupSource = signupSource == null ? SignupSource.INTIP : signupSource;
    }

    public boolean isIntipMember() {
        return this.intipJoinedAt != null;
    }

    public boolean markIntipJoined(LocalDateTime now) {
        if (this.intipJoinedAt != null) {
            return false;
        }
        this.intipJoinedAt = now;
        touchProfileModifiedAt();
        return true;
    }

    public void setIsAcademicVerified(Boolean isAcademicVerified) {
        this.isAcademicVerified = isAcademicVerified;
    }

    public void setExamNo(String examNo) {
        this.examNo = examNo;
    }

    public void setFreshmanVerifyHash(String freshmanVerifyHash) {
        this.freshmanVerifyHash = freshmanVerifyHash;
    }

    public void setFreshmanExpiresAt(LocalDateTime freshmanExpiresAt) {
        this.freshmanExpiresAt = freshmanExpiresAt;
    }

    public boolean isFreshmanExpired(LocalDateTime now) {
        return this.memberType == MemberType.FRESHMAN
                && this.freshmanExpiresAt != null
                && now.isAfter(this.freshmanExpiresAt);
    }

    public static LocalDateTime calculateFreshmanExpiresAt(LocalDateTime now) {
        int admissionYear = now.getMonthValue() >= 11 ? now.getYear() + 1 : now.getYear();
        return LocalDateTime.of(admissionYear, 3, 31, 23, 59, 59);
    }

    public void completeOnboarding(String nickname, Long fireId, String realName, RealNameSource source, SchoolDepartment dept, Boolean isVerified) {
        this.nickname = nickname;
        this.fireId = fireId;
        this.realName = realName;
        this.realNameSource = source;
        this.schoolDepartment = dept;
        this.isAcademicVerified = isVerified;
        this.onboardingCompleted = true;
        this.termsAgreed = true;
        if (this.intipJoinedAt == null) {
            this.intipJoinedAt = LocalDateTime.now();
        }
        touchProfileModifiedAt();
    }

    public void upgradeFromFreshman(String regularStudentId) {
        this.studentId = regularStudentId;
        this.memberType = MemberType.STUDENT;
        this.isAcademicVerified = true;
        this.onboardingCompleted = true;
        this.freshmanExpiresAt = null;
        this.freshmanVerifyHash = null;
        if (this.intipJoinedAt == null) {
            this.intipJoinedAt = LocalDateTime.now();
        }
        touchProfileModifiedAt();
    }

    public void upgradeToStudent(String officialStudentId, String realName, SchoolDepartment schoolDept) {
        this.studentId = officialStudentId;
        this.memberType = MemberType.STUDENT;
        this.isAcademicVerified = true;
        this.onboardingCompleted = true;
        this.freshmanExpiresAt = null;
        this.freshmanVerifyHash = null;
        if (realName != null && !realName.isBlank()) {
            this.realName = realName;
            this.realNameSource = RealNameSource.PORTAL_SCRAPE;
        }
        if (schoolDept != null) {
            this.schoolDepartment = schoolDept;
        }
        if (this.intipJoinedAt == null) {
            this.intipJoinedAt = LocalDateTime.now();
        }
        touchProfileModifiedAt();
    }

    public void syncOfficialAcademic(String officialName, SchoolDepartment dept) {
        this.realName = officialName;
        this.realNameSource = RealNameSource.PORTAL_SCRAPE;
        this.schoolDepartment = dept;
        this.isAcademicVerified = true;
        touchProfileModifiedAt();
    }
}
