package kr.inuappcenterportal.inuportal.domain.chat.service;

import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatRoom;
import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatRoomAutoJoinRule;
import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatRoomMember;
import kr.inuappcenterportal.inuportal.domain.chat.dto.AdminChatRoomPresetPreviewItemDto;
import kr.inuappcenterportal.inuportal.domain.chat.dto.AdminChatRoomPresetRequestDto;
import kr.inuappcenterportal.inuportal.domain.chat.dto.AdminEligibleCountPreviewRequestDto;
import kr.inuappcenterportal.inuportal.domain.chat.dto.AdminEligibleCountPreviewResponseDto;
import kr.inuappcenterportal.inuportal.domain.chat.enums.AutoJoinTargetType;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatIdentityMode;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatMemberStatus;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatRoomType;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatRoomAutoJoinRuleRepository;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatRoomMemberRepository;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatRoomRepository;
import kr.inuappcenterportal.inuportal.domain.department.enums.College;
import kr.inuappcenterportal.inuportal.domain.department.model.SchoolDepartment;
import kr.inuappcenterportal.inuportal.domain.department.repository.SchoolDepartmentRepository;
import kr.inuappcenterportal.inuportal.domain.member.enums.MemberType;
import kr.inuappcenterportal.inuportal.domain.member.event.MemberAffiliationChangedEvent;
import kr.inuappcenterportal.inuportal.domain.member.model.Member;
import kr.inuappcenterportal.inuportal.domain.member.repository.MemberRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OfficialChatRoomServiceTest {

    @Mock
    private ChatRoomRepository chatRoomRepository;
    @Mock
    private ChatRoomMemberRepository chatRoomMemberRepository;
    @Mock
    private ChatRoomAutoJoinRuleRepository autoJoinRuleRepository;
    @Mock
    private MemberRepository memberRepository;
    @Mock
    private SchoolDepartmentRepository schoolDepartmentRepository;
    @Mock
    private ChatRedisService chatRedisService;

    @InjectMocks
    private OfficialChatRoomService officialChatRoomService;

    private Member member(long id, String studentId, SchoolDepartment dept) {
        Member m = Member.builder().studentId(studentId).roles(List.of("ROLE_USER")).build();
        ReflectionTestUtils.setField(m, "id", id);
        ReflectionTestUtils.setField(m, "intipJoinedAt", LocalDateTime.now().minusDays(1));
        if (dept != null) {
            m.updateSchoolDepartment(dept);
        }
        return m;
    }

    private ChatRoom room(long id, String title, int maxCapacity, Member creator) {
        ChatRoom r = ChatRoom.builder()
                .title(title)
                .maxCapacity(maxCapacity)
                .type(ChatRoomType.OPEN)
                .identityMode(ChatIdentityMode.REAL_NAME)
                .creator(creator)
                .isOfficial(true)
                .build();
        ReflectionTestUtils.setField(r, "id", id);
        return r;
    }

    @Test
    @DisplayName("syncEligibleMembers는 이력이 없는 대상 회원만 추가하고 LEFT/KICKED 이력이 있는 회원은 재초대하지 않는다")
    void syncEligibleMembers_skipsLeftAndKickedMembers() {
        Member admin = member(1L, "202000001", null);
        Member newFreshman = member(2L, "202700001", null);
        Member leftFreshman = member(3L, "202700002", null);
        Member senior = member(4L, "202200001", null);

        ChatRoom r = room(10L, "2027 신입생 톡방", 100, admin);
        ChatRoomAutoJoinRule rule = ChatRoomAutoJoinRule.builder()
                .chatRoom(r)
                .targetType(AutoJoinTargetType.ADMISSION_YEAR)
                .targetValue("2027")
                .autoJoinEnabled(true)
                .discoverable(false)
                .build();

        when(autoJoinRuleRepository.findByChatRoomId(10L)).thenReturn(Optional.of(rule));
        when(chatRoomMemberRepository.findMemberIdsByChatRoomId(10L)).thenReturn(Set.of(1L, 3L));
        when(chatRoomMemberRepository.countByChatRoomAndStatus(r, ChatMemberStatus.JOINED))
                .thenReturn(1, 2);
        when(memberRepository.findAllActive()).thenReturn(List.of(admin, newFreshman, leftFreshman, senior));

        OfficialChatRoomService.SyncResult result = officialChatRoomService.syncEligibleMembers(10L);

        assertThat(result.addedCount()).isEqualTo(1);
        assertThat(result.skippedCount()).isEqualTo(1); // leftFreshman
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<ChatRoomMember>> captor = ArgumentCaptor.forClass(List.class);
        verify(chatRoomMemberRepository).saveAll(captor.capture());
        assertThat(captor.getValue()).hasSize(1);
        assertThat(captor.getValue().get(0).getMember().getId()).isEqualTo(2L);
    }

    @Test
    @DisplayName("학과 변경 시 이전 학과방·이전 단과대방은 자동 LEFT 되고 새 학과방·새 단과대방은 자동 참여된다")
    void handleMemberAffiliationChanged_leavesOldDeptAndCollegeAndJoinsNew() {
        SchoolDepartment cse = SchoolDepartment.create("0000077", "컴퓨터공학부", 2026, "1");
        SchoolDepartment biz = SchoolDepartment.create("JA01", "경영학부", 2026, "1");
        Member admin = member(1L, "202000001", null);
        // 경영학부로 전과한 상태
        Member student = member(2L, "202500001", biz);

        ChatRoom cseRoom = room(10L, "컴퓨터공학부 톡방", 500, admin);
        ChatRoom itCollegeRoom = room(11L, "정보기술대학 톡방", 500, admin);
        ChatRoom bizRoom = room(12L, "경영학부 톡방", 500, admin);
        ChatRoom bizCollegeRoom = room(13L, "경영대학 톡방", 500, admin);

        ChatRoomAutoJoinRule cseRule = ChatRoomAutoJoinRule.builder()
                .chatRoom(cseRoom).targetType(AutoJoinTargetType.SCHOOL_DEPARTMENT).targetValue("0000077")
                .autoJoinEnabled(true).discoverable(false).build();
        ChatRoomAutoJoinRule itRule = ChatRoomAutoJoinRule.builder()
                .chatRoom(itCollegeRoom).targetType(AutoJoinTargetType.COLLEGE).targetValue(College.COLLEGE_OF_INFORMATION_TECHNOLOGY.name())
                .autoJoinEnabled(true).discoverable(false).build();
        ChatRoomAutoJoinRule bizRule = ChatRoomAutoJoinRule.builder()
                .chatRoom(bizRoom).targetType(AutoJoinTargetType.SCHOOL_DEPARTMENT).targetValue("JA01")
                .autoJoinEnabled(true).discoverable(false).build();
        ChatRoomAutoJoinRule bizCollegeRule = ChatRoomAutoJoinRule.builder()
                .chatRoom(bizCollegeRoom).targetType(AutoJoinTargetType.COLLEGE).targetValue(College.COLLEGE_OF_BUSINESS_ADMINISTRATION.name())
                .autoJoinEnabled(true).discoverable(false).build();

        ChatRoomMember oldCseMembership = ChatRoomMember.builder().chatRoom(cseRoom).member(student).build();
        ChatRoomMember oldItMembership = ChatRoomMember.builder().chatRoom(itCollegeRoom).member(student).build();

        when(memberRepository.findById(2L)).thenReturn(Optional.of(student));
        when(autoJoinRuleRepository.findAllActiveRulesWithChatRoom())
                .thenReturn(List.of(cseRule, itRule, bizRule, bizCollegeRule));
        when(chatRoomMemberRepository.findByChatRoomAndMember(cseRoom, student)).thenReturn(Optional.of(oldCseMembership));
        when(chatRoomMemberRepository.findByChatRoomAndMember(itCollegeRoom, student)).thenReturn(Optional.of(oldItMembership));
        when(chatRoomMemberRepository.existsByChatRoomAndMember(bizRoom, student)).thenReturn(false);
        when(chatRoomMemberRepository.existsByChatRoomAndMember(bizCollegeRoom, student)).thenReturn(false);
        when(chatRoomMemberRepository.countByChatRoomAndStatus(any(ChatRoom.class), eq(ChatMemberStatus.JOINED))).thenReturn(10);

        officialChatRoomService.handleMemberAffiliationChanged(new MemberAffiliationChangedEvent(2L, true));

        assertThat(oldCseMembership.getStatus()).isEqualTo(ChatMemberStatus.LEFT);
        assertThat(oldItMembership.getStatus()).isEqualTo(ChatMemberStatus.LEFT);
        verify(chatRedisService).removeUserFromRoom(10L, 2L);
        verify(chatRedisService).removeUserFromRoom(11L, 2L);
        verify(chatRoomMemberRepository, org.mockito.Mockito.times(2)).save(any(ChatRoomMember.class));
    }

    @Test
    @DisplayName("신입생 프리셋 일괄 생성 시 이미 동일 활성 규칙이 있으면 중복 생성을 스킵한다")
    void createPresetRooms_freshmanYear_skipsDuplicate() {
        Member admin = member(1L, "202000001", null);
        when(memberRepository.findById(1L)).thenReturn(Optional.of(admin));
        when(autoJoinRuleRepository.existsActiveRuleByTarget(AutoJoinTargetType.ADMISSION_YEAR, "2027", null))
                .thenReturn(true);

        AdminChatRoomPresetRequestDto dto = new AdminChatRoomPresetRequestDto();
        ReflectionTestUtils.setField(dto, "presetType", AdminChatRoomPresetRequestDto.PresetType.FRESHMAN_YEAR);
        ReflectionTestUtils.setField(dto, "admissionYear", 2027);

        OfficialChatRoomService.PresetResult result = officialChatRoomService.createPresetRooms(dto, 1L);

        assertThat(result.createdCount()).isEqualTo(0);
        assertThat(result.skippedCount()).isEqualTo(1);
        verify(chatRoomRepository, never()).save(any());
    }

    @Test
    @DisplayName("학과 + 입학년도 교집합 규칙은 해당 학과이면서 해당 연도인 수험번호 신입생/포털 재학생만 매칭한다")
    void departmentAndAdmissionYearIntersection_matchesOnlyBoth() {
        SchoolDepartment cse = SchoolDepartment.create("0000077", "컴퓨터공학부", 2026, "1");
        SchoolDepartment biz = SchoolDepartment.create("JA01", "경영학부", 2026, "1");

        Member cseFreshman2026 = member(1L, "FRESHMAN_TMP_1", cse);
        ReflectionTestUtils.setField(cseFreshman2026, "memberType", MemberType.FRESHMAN);
        ReflectionTestUtils.setField(cseFreshman2026, "freshmanExpiresAt", LocalDateTime.of(2026, 3, 31, 23, 59, 59));
        Member cseStudent2026 = member(2L, "202600001", cse);
        Member cseStudent2025 = member(3L, "202500001", cse);
        Member bizStudent2026 = member(4L, "202600002", biz);

        when(memberRepository.findAllActive()).thenReturn(List.of(cseFreshman2026, cseStudent2026, cseStudent2025, bizStudent2026));

        AdminEligibleCountPreviewRequestDto req = new AdminEligibleCountPreviewRequestDto();
        ReflectionTestUtils.setField(req, "targetType", AutoJoinTargetType.SCHOOL_DEPARTMENT);
        ReflectionTestUtils.setField(req, "targetValue", "0000077");
        ReflectionTestUtils.setField(req, "targetAdmissionYear", "2026");

        AdminEligibleCountPreviewResponseDto res = officialChatRoomService.previewEligibleCount(req);
        assertThat(res.eligibleCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("일괄 생성 미리보기는 DB 저장 없이 예상 인원/중복 여부와 '공식' 문구가 빠진 기본 설명을 반환한다")
    void previewPresetRooms_returnsPreviewWithoutSavingAndWithoutOfficialWord() {
        SchoolDepartment cse = SchoolDepartment.create("0000077", "컴퓨터공학부", 2026, "1");
        SchoolDepartment biz = SchoolDepartment.create("JA01", "경영학부", 2026, "1");
        Member cseStudent2026 = member(1L, "202600001", cse);
        Member cseStudent2025 = member(2L, "202500001", cse);

        when(schoolDepartmentRepository.findAllByActiveTrueOrderByNameAscCodeAsc()).thenReturn(List.of(cse, biz));
        when(memberRepository.findAllActive()).thenReturn(List.of(cseStudent2026, cseStudent2025));
        when(autoJoinRuleRepository.existsActiveRuleByTarget(AutoJoinTargetType.SCHOOL_DEPARTMENT, "0000077", "2026"))
                .thenReturn(true);
        when(autoJoinRuleRepository.existsActiveRuleByTarget(AutoJoinTargetType.SCHOOL_DEPARTMENT, "JA01", "2026"))
                .thenReturn(false);

        AdminChatRoomPresetRequestDto dto = new AdminChatRoomPresetRequestDto();
        ReflectionTestUtils.setField(dto, "presetType", AdminChatRoomPresetRequestDto.PresetType.ALL_DEPARTMENTS);
        ReflectionTestUtils.setField(dto, "admissionYear", 2026);

        List<AdminChatRoomPresetPreviewItemDto> preview = officialChatRoomService.previewPresetRooms(dto);

        assertThat(preview).hasSize(2);
        assertThat(preview.get(0).title()).isEqualTo("2026 컴퓨터공학부 톡방");
        assertThat(preview.get(0).description()).doesNotContain("공식");
        assertThat(preview.get(0).eligibleCount()).isEqualTo(1);
        assertThat(preview.get(0).alreadyExists()).isTrue();
        assertThat(preview.get(1).title()).isEqualTo("2026 경영학부 톡방");
        assertThat(preview.get(1).alreadyExists()).isFalse();
        verify(chatRoomRepository, never()).save(any());
    }

    @Test
    @DisplayName("선택한 학과(selectedTargetValues)만 커스텀 제목 템플릿으로 생성한다")
    void createPresetRooms_createsOnlySelectedTargetsWithCustomTemplate() {
        SchoolDepartment cse = SchoolDepartment.create("0000077", "컴퓨터공학부", 2026, "1");
        SchoolDepartment biz = SchoolDepartment.create("JA01", "경영학부", 2026, "1");
        Member admin = member(1L, "202000001", null);

        when(memberRepository.findById(1L)).thenReturn(Optional.of(admin));
        when(schoolDepartmentRepository.findAllByActiveTrueOrderByNameAscCodeAsc()).thenReturn(List.of(cse, biz));
        when(autoJoinRuleRepository.existsActiveRuleByTarget(AutoJoinTargetType.SCHOOL_DEPARTMENT, "JA01", "2026"))
                .thenReturn(false);
        when(chatRoomRepository.save(any(ChatRoom.class))).thenAnswer(inv -> {
            ChatRoom r = inv.getArgument(0);
            ReflectionTestUtils.setField(r, "id", 99L);
            return r;
        });

        AdminChatRoomPresetRequestDto dto = new AdminChatRoomPresetRequestDto();
        ReflectionTestUtils.setField(dto, "presetType", AdminChatRoomPresetRequestDto.PresetType.ALL_DEPARTMENTS);
        ReflectionTestUtils.setField(dto, "admissionYear", 2026);
        ReflectionTestUtils.setField(dto, "selectedTargetValues", List.of("JA01"));
        ReflectionTestUtils.setField(dto, "titleTemplate", "{year}학번 {name} 신입생방");
        ReflectionTestUtils.setField(dto, "autoJoinEnabled", false);

        OfficialChatRoomService.PresetResult result = officialChatRoomService.createPresetRooms(dto, 1L);

        assertThat(result.createdCount()).isEqualTo(1);
        assertThat(result.skippedCount()).isEqualTo(0);
        ArgumentCaptor<ChatRoom> roomCaptor = ArgumentCaptor.forClass(ChatRoom.class);
        verify(chatRoomRepository).save(roomCaptor.capture());
        assertThat(roomCaptor.getValue().getTitle()).isEqualTo("2026학번 경영학부 신입생방");
        // 방 생성 시 생성자 개인 계정을 참여자로 자동 추가하지 않는다.
        verify(chatRoomMemberRepository, never()).save(any(ChatRoomMember.class));
    }
}
