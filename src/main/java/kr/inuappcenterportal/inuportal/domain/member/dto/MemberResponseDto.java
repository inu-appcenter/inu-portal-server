package kr.inuappcenterportal.inuportal.domain.member.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import kr.inuappcenterportal.inuportal.domain.member.enums.MemberType;
import kr.inuappcenterportal.inuportal.domain.member.enums.SignupSource;
import kr.inuappcenterportal.inuportal.domain.member.model.Member;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatNotificationMode;
import kr.inuappcenterportal.inuportal.domain.department.enums.Department;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import java.time.LocalDateTime;

@Schema(description = "회원정보 응답Dto")
@Getter
@NoArgsConstructor
public class MemberResponseDto {

    @Schema(description = "회원의 데이터베이스 아이디값")
    private Long id;

    @Schema(description = "닉네임",example = "인천대팁쟁이")
    private String nickname;

    @Schema(description = "실명. 없으면 null", example = "최경민")
    private String realName;

    @Schema(description = "표시 이름. 실명이 있으면 실명, 없으면 닉네임", example = "최경민")
    private String displayName;

    @Schema(description = "true면 이름 설정 화면으로 한 번 보낸다(닉네임이 학번 그대로이고 실명이 없음)", example = "false")
    private boolean needsRealName;

    @Schema(description = "횃불이 이미지 번호")
    private Long fireId;

    @Schema(description = "회원의 권한")
    private String role;

    @Schema(description = "학과")
    private String department;

    private String departmentCode;

    private String studentId;

    @Schema(description = "약관 동의 여부", example = "false")
    private Boolean termsAgreed;

    @Schema(description = "가입 시각")
    private LocalDateTime joinedAt;

    @Schema(description = "회원정보 마지막 수정 시각")
    private LocalDateTime profileModifiedAt;

    @Schema(description = "마지막 접속 시각")
    private LocalDateTime lastSeenAt;

    @Schema(description = "전체 채팅 알림 수신 여부")
    private Boolean chatPushEnabled;

    @Schema(description = "전체 채팅 알림 모드 (NORMAL, SILENT, OFF)")
    private ChatNotificationMode chatNotificationMode;

    @Schema(description = "주변 친구 찾기 위치 노출 여부")
    private Boolean nearbyVisibility;

    @Schema(description = "회원 유형 (STUDENT, FACULTY, FRESHMAN)")
    private MemberType memberType;

    @Schema(description = "온보딩 완료 여부")
    private Boolean onboardingCompleted;

    @Schema(description = "온보딩 필요 여부")
    private boolean needsOnboarding;

    @Schema(description = "공식 학적 인증 여부")
    private Boolean isAcademicVerified;

    @Schema(description = "실명 수정 횟수")
    private Integer realNameEditCount;

    @Schema(description = "실명 수정 가능 여부 (포털 인증 완료 또는 1회 수정 소진 시 false)")
    private boolean canEditRealName;

    @Schema(description = "수험번호 (신입생)")
    private String examNo;

    @Schema(description = "최초 가입 유입 출처 (INTIP, SUGANG)")
    private SignupSource signupSource;

    @Schema(description = "intip 정식 가입 시각. 수강신청 전용 계정은 null")
    private LocalDateTime intipJoinedAt;

    @Schema(description = "intip 정식 회원 여부")
    @JsonProperty("isIntipMember")
    private boolean intipMember;

    @Builder
    private MemberResponseDto(Member member, String role, Department department) {
        this.id = member.getId();
        this.nickname = member.getNickname();
        this.realName = member.getRealName();
        this.displayName = member.getDisplayName();
        this.needsRealName = member.needsRealName();
        this.fireId = member.getFireId();
        this.role = role;
        this.department = department == null? null : department.getDepartmentName();
        if (member.getSchoolDepartment() != null) {
            this.department = member.getSchoolDepartment().getName();
            this.departmentCode = member.getSchoolDepartment().getCode();
        }
        this.studentId = member.getStudentId();
        this.termsAgreed = member.getTermsAgreed();
        this.joinedAt = member.getJoinedAt();
        this.profileModifiedAt = member.getProfileModifiedAt();
        this.lastSeenAt = member.getLastSeenAt();
        this.chatNotificationMode = member.getResolvedChatNotificationMode();
        this.chatPushEnabled = (this.chatNotificationMode != ChatNotificationMode.OFF);
        this.nearbyVisibility = Boolean.TRUE.equals(member.getNearbyVisibility());
        this.memberType = member.getMemberType();
        this.onboardingCompleted = Boolean.TRUE.equals(member.getOnboardingCompleted());
        this.needsOnboarding = !this.onboardingCompleted;
        this.isAcademicVerified = Boolean.TRUE.equals(member.getIsAcademicVerified());
        this.realNameEditCount = member.getRealNameEditCountValue();
        this.canEditRealName = member.canEditRealName();
        this.examNo = member.getExamNo();
        this.signupSource = member.getSignupSource() != null ? member.getSignupSource() : SignupSource.INTIP;
        this.intipJoinedAt = member.getIntipJoinedAt();
        this.intipMember = member.isIntipMember();
    }

    public static MemberResponseDto userMember(Member member){
        return MemberResponseDto.builder().member(member).role("user").department(member.getDepartment()).build();
    }
    public static MemberResponseDto adminMember(Member member){
        return MemberResponseDto.builder().member(member).role("admin").department(member.getDepartment()).build();
    }
}
