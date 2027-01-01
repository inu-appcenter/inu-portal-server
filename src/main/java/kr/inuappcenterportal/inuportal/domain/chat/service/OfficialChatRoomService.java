package kr.inuappcenterportal.inuportal.domain.chat.service;

import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatRoom;
import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatRoomAutoJoinRule;
import kr.inuappcenterportal.inuportal.domain.chat.domain.ChatRoomMember;
import kr.inuappcenterportal.inuportal.domain.chat.dto.AdminChatRoomPresetRequestDto;
import kr.inuappcenterportal.inuportal.domain.chat.dto.AdminOfficialChatRoomCreateRequestDto;
import kr.inuappcenterportal.inuportal.domain.chat.dto.AdminOfficialChatRoomResponseDto;
import kr.inuappcenterportal.inuportal.domain.chat.enums.AutoJoinTargetType;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatIdentityMode;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatMemberStatus;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatRoomStatus;
import kr.inuappcenterportal.inuportal.domain.chat.enums.ChatRoomType;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatRoomAutoJoinRuleRepository;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatRoomMemberRepository;
import kr.inuappcenterportal.inuportal.domain.chat.repository.ChatRoomRepository;
import kr.inuappcenterportal.inuportal.domain.department.enums.College;
import kr.inuappcenterportal.inuportal.domain.department.model.SchoolDepartment;
import kr.inuappcenterportal.inuportal.domain.department.repository.SchoolDepartmentRepository;
import kr.inuappcenterportal.inuportal.domain.member.event.MemberAffiliationChangedEvent;
import kr.inuappcenterportal.inuportal.domain.member.model.Member;
import kr.inuappcenterportal.inuportal.domain.member.repository.MemberRepository;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyErrorCode;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class OfficialChatRoomService {

    private static final int BATCH_SIZE = 500;
    private static final Set<College> REGULAR_COLLEGES = EnumSet.of(
            College.COLLEGE_OF_HUMANITIES,
            College.COLLEGE_OF_NATURAL_SCIENCES,
            College.COLLEGE_OF_SOCIAL_SCIENCES,
            College.COLLEGE_OF_GLOBAL_ECONOMICS_AND_TRADE,
            College.COLLEGE_OF_ENGINEERING,
            College.COLLEGE_OF_INFORMATION_TECHNOLOGY,
            College.COLLEGE_OF_BUSINESS_ADMINISTRATION,
            College.COLLEGE_OF_ARTS_AND_PHYSICAL_EDUCATION,
            College.COLLEGE_OF_EDUCATION,
            College.COLLEGE_OF_URBAN_SCIENCE,
            College.COLLEGE_OF_LIFE_SCIENCES_AND_BIOTECHNOLOGY,
            College.COLLEGE_OF_INTERDISCIPLINARY_STUDIES
    );

    private final ChatRoomRepository chatRoomRepository;
    private final ChatRoomMemberRepository chatRoomMemberRepository;
    private final ChatRoomAutoJoinRuleRepository autoJoinRuleRepository;
    private final MemberRepository memberRepository;
    private final SchoolDepartmentRepository schoolDepartmentRepository;
    private final ChatRedisService chatRedisService;

    public record SyncResult(Long roomId, int addedCount, int skippedCount) {
    }

    public record PresetResult(int createdCount, int skippedCount, int totalAutoJoinedCount) {
    }

    public record CreateResult(AdminOfficialChatRoomResponseDto room, int autoJoinedCount) {
    }

    @Transactional(readOnly = true)
    public List<AdminOfficialChatRoomResponseDto> getOfficialRooms() {
        List<ChatRoomAutoJoinRule> rules = autoJoinRuleRepository.findAllWithChatRoomOrderByIdDesc();
        if (rules.isEmpty()) {
            return List.of();
        }
        List<Long> roomIds = rules.stream().map(r -> r.getChatRoom().getId()).toList();
        Map<Long, Integer> participantCounts = new HashMap<>();
        chatRoomMemberRepository.countParticipantsByRoomIds(roomIds, ChatMemberStatus.JOINED)
                .forEach(row -> participantCounts.put((Long) row[0], ((Number) row[1]).intValue()));

        return rules.stream()
                .map(r -> AdminOfficialChatRoomResponseDto.of(r, participantCounts.getOrDefault(r.getChatRoom().getId(), 0)))
                .toList();
    }

    @Transactional
    public CreateResult createOfficialRoom(AdminOfficialChatRoomCreateRequestDto dto, Long adminId) {
        Member admin = memberRepository.findById(adminId)
                .orElseThrow(() -> new MyException(MyErrorCode.USER_NOT_FOUND));

        String normalizedTargetValue = normalizeTargetValue(dto.getTargetType(), dto.getTargetValue());
        ChatRoom chatRoom = chatRoomRepository.save(ChatRoom.builder()
                .title(dto.getTitle().trim())
                .description(dto.getDescription())
                .maxCapacity(dto.getMaxCapacity())
                .isAnonymous(dto.getIdentityMode().isAnonymous())
                .identityMode(dto.getIdentityMode())
                .type(ChatRoomType.OPEN)
                .creator(admin)
                .isOfficial(true)
                .build());

        ChatRoomAutoJoinRule rule = autoJoinRuleRepository.save(ChatRoomAutoJoinRule.builder()
                .chatRoom(chatRoom)
                .targetType(dto.getTargetType())
                .targetValue(normalizedTargetValue)
                .autoJoinEnabled(dto.isAutoJoinEnabled())
                .discoverable(dto.isDiscoverable())
                .startsAt(dto.getStartsAt())
                .endsAt(dto.getEndsAt())
                .build());

        chatRoomMemberRepository.save(ChatRoomMember.builder()
                .chatRoom(chatRoom)
                .member(admin)
                .build());

        int addedCount = 0;
        if (dto.isAutoJoinEnabled()) {
            addedCount = syncEligibleMembers(chatRoom.getId()).addedCount();
        }
        int currentParticipants = chatRoomMemberRepository.countByChatRoomAndStatus(chatRoom, ChatMemberStatus.JOINED);
        return new CreateResult(AdminOfficialChatRoomResponseDto.of(rule, currentParticipants), addedCount);
    }

    @Transactional
    public PresetResult createPresetRooms(AdminChatRoomPresetRequestDto dto, Long adminId) {
        Member admin = memberRepository.findById(adminId)
                .orElseThrow(() -> new MyException(MyErrorCode.USER_NOT_FOUND));
        ChatIdentityMode mode = dto.getIdentityMode() != null ? dto.getIdentityMode() : ChatIdentityMode.REAL_NAME;

        int created = 0;
        int skipped = 0;
        int totalJoined = 0;

        switch (dto.getPresetType()) {
            case FRESHMAN_YEAR -> {
                if (dto.getAdmissionYear() == null || dto.getAdmissionYear() < 2000 || dto.getAdmissionYear() > 2100) {
                    throw new MyException(MyErrorCode.INVALID_INPUT);
                }
                String year = String.valueOf(dto.getAdmissionYear());
                if (autoJoinRuleRepository.existsActiveRuleByTarget(AutoJoinTargetType.ADMISSION_YEAR, year)) {
                    skipped++;
                } else {
                    int capacity = dto.getMaxCapacity() != null ? dto.getMaxCapacity() : 3000;
                    totalJoined += createPresetSingle(admin, year + " 신입생 톡방", year + "학번 공식 신입생 톡방이에요.",
                            capacity, mode, AutoJoinTargetType.ADMISSION_YEAR, year);
                    created++;
                }
            }
            case ALL_COLLEGES -> {
                int capacity = dto.getMaxCapacity() != null ? dto.getMaxCapacity() : 2000;
                for (College college : REGULAR_COLLEGES) {
                    if (autoJoinRuleRepository.existsActiveRuleByTarget(AutoJoinTargetType.COLLEGE, college.name())) {
                        skipped++;
                        continue;
                    }
                    totalJoined += createPresetSingle(admin, college.getCollegeName() + " 톡방",
                            college.getCollegeName() + " 공식 소속 톡방이에요.",
                            capacity, mode, AutoJoinTargetType.COLLEGE, college.name());
                    created++;
                }
            }
            case ALL_DEPARTMENTS -> {
                int capacity = dto.getMaxCapacity() != null ? dto.getMaxCapacity() : 1000;
                List<SchoolDepartment> departments = schoolDepartmentRepository.findAllByActiveTrueOrderByNameAscCodeAsc();
                for (SchoolDepartment dept : departments) {
                    if (autoJoinRuleRepository.existsActiveRuleByTarget(AutoJoinTargetType.SCHOOL_DEPARTMENT, dept.getCode())) {
                        skipped++;
                        continue;
                    }
                    totalJoined += createPresetSingle(admin, dept.getName() + " 톡방",
                            dept.getName() + " 공식 소속 톡방이에요.",
                            capacity, mode, AutoJoinTargetType.SCHOOL_DEPARTMENT, dept.getCode());
                    created++;
                }
            }
        }

        return new PresetResult(created, skipped, totalJoined);
    }

    private int createPresetSingle(Member admin, String title, String description, int maxCapacity,
                                   ChatIdentityMode mode, AutoJoinTargetType targetType, String targetValue) {
        ChatRoom room = chatRoomRepository.save(ChatRoom.builder()
                .title(title)
                .description(description)
                .maxCapacity(maxCapacity)
                .isAnonymous(mode.isAnonymous())
                .identityMode(mode)
                .type(ChatRoomType.OPEN)
                .creator(admin)
                .isOfficial(true)
                .build());

        autoJoinRuleRepository.save(ChatRoomAutoJoinRule.builder()
                .chatRoom(room)
                .targetType(targetType)
                .targetValue(targetValue)
                .autoJoinEnabled(true)
                .discoverable(false)
                .build());

        chatRoomMemberRepository.save(ChatRoomMember.builder()
                .chatRoom(room)
                .member(admin)
                .build());

        return syncEligibleMembers(room.getId()).addedCount();
    }

    /**
     * 규칙에 맞는 활성 회원 중 chat_room_member 이력이 없는 회원만 무알림으로 추가한다.
     * LEFT / KICKED 이력이 있는 회원은 절대 재초대하지 않는다.
     */
    @Transactional
    public SyncResult syncEligibleMembers(Long roomId) {
        ChatRoomAutoJoinRule rule = autoJoinRuleRepository.findByChatRoomId(roomId)
                .orElseThrow(() -> new MyException(MyErrorCode.NOT_FOUND_CHATROOM));
        ChatRoom room = rule.getChatRoom();
        if (room.getStatus() != ChatRoomStatus.ACTIVE || !rule.isActiveAt(LocalDateTime.now())) {
            return new SyncResult(roomId, 0, 0);
        }

        Set<Long> existingMemberIds = chatRoomMemberRepository.findMemberIdsByChatRoomId(roomId);
        int currentJoined = chatRoomMemberRepository.countByChatRoomAndStatus(room, ChatMemberStatus.JOINED);
        int remainingCapacity = Math.max(0, room.getMaxCapacity() - currentJoined);

        List<Member> activeMembers = memberRepository.findAllActive();
        List<ChatRoomMember> toInsert = new ArrayList<>();
        int skipped = 0;

        for (Member candidate : activeMembers) {
            if (!rule.matchesMember(candidate)) {
                continue;
            }
            if (existingMemberIds.contains(candidate.getId())) {
                skipped++;
                continue;
            }
            if (toInsert.size() >= remainingCapacity) {
                skipped++;
                continue;
            }
            toInsert.add(ChatRoomMember.builder()
                    .chatRoom(room)
                    .member(candidate)
                    .build());
            if (toInsert.size() % BATCH_SIZE == 0) {
                chatRoomMemberRepository.saveAll(toInsert);
                toInsert.clear();
            }
        }
        int totalAdded = 0;
        if (!toInsert.isEmpty()) {
            chatRoomMemberRepository.saveAll(toInsert);
        }
        int afterJoined = chatRoomMemberRepository.countByChatRoomAndStatus(room, ChatMemberStatus.JOINED);
        totalAdded = Math.max(0, afterJoined - currentJoined);
        return new SyncResult(roomId, totalAdded, skipped);
    }

    @Transactional
    public boolean toggleAutoJoin(Long roomId) {
        ChatRoomAutoJoinRule rule = autoJoinRuleRepository.findByChatRoomId(roomId)
                .orElseThrow(() -> new MyException(MyErrorCode.NOT_FOUND_CHATROOM));
        return rule.toggleAutoJoinEnabled();
    }

    @Transactional
    public void closeOfficialRoom(Long roomId) {
        ChatRoomAutoJoinRule rule = autoJoinRuleRepository.findByChatRoomId(roomId)
                .orElseThrow(() -> new MyException(MyErrorCode.NOT_FOUND_CHATROOM));
        rule.getChatRoom().close();
        rule.setAutoJoinEnabled(false);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void handleMemberAffiliationChanged(MemberAffiliationChangedEvent event) {
        if (event == null || event.memberId() == null) {
            return;
        }
        Member member = memberRepository.findById(event.memberId()).orElse(null);
        if (member == null || member.isWithdrawn() || !member.isIntipMember()) {
            return;
        }

        LocalDateTime now = LocalDateTime.now();
        List<ChatRoomAutoJoinRule> activeRules = autoJoinRuleRepository.findAllActiveRulesWithChatRoom();
        if (activeRules.isEmpty()) {
            return;
        }

        // 1. 학과 변경 시 이전 학과/단과대 방에서 자동 LEFT 처리
        if (event.leaveMismatchedDepartmentRooms()) {
            for (ChatRoomAutoJoinRule rule : activeRules) {
                if (rule.getTargetType() != AutoJoinTargetType.SCHOOL_DEPARTMENT
                        && rule.getTargetType() != AutoJoinTargetType.COLLEGE) {
                    continue;
                }
                if (rule.matchesMember(member)) {
                    continue;
                }
                chatRoomMemberRepository.findByChatRoomAndMember(rule.getChatRoom(), member)
                        .filter(cm -> cm.getStatus() == ChatMemberStatus.JOINED)
                        .ifPresent(cm -> {
                            cm.leave();
                            chatRedisService.removeUserFromRoom(rule.getChatRoom().getId(), member.getId());
                            log.info("[자동퇴장] 학과 변경으로 이전 소속방 퇴장 memberId={}, roomId={}",
                                    member.getId(), rule.getChatRoom().getId());
                        });
            }
        }

        // 2. 조건에 맞는 활성 방에 이력이 없을 때만 무알림 자동참여 (LEFT/KICKED 재초대 방지)
        for (ChatRoomAutoJoinRule rule : activeRules) {
            if (!rule.isActiveAt(now) || !rule.matchesMember(member)) {
                continue;
            }
            ChatRoom room = rule.getChatRoom();
            if (chatRoomMemberRepository.existsByChatRoomAndMember(room, member)) {
                continue;
            }
            int currentJoined = chatRoomMemberRepository.countByChatRoomAndStatus(room, ChatMemberStatus.JOINED);
            if (currentJoined >= room.getMaxCapacity()) {
                continue;
            }
            chatRoomMemberRepository.save(ChatRoomMember.builder()
                    .chatRoom(room)
                    .member(member)
                    .build());
            log.info("[자동참여] 소속 규칙 매칭 자동참여 memberId={}, roomId={}, targetType={}",
                    member.getId(), room.getId(), rule.getTargetType());
        }
    }

    private String normalizeTargetValue(AutoJoinTargetType targetType, String targetValue) {
        if (targetType == AutoJoinTargetType.ALL || targetType == AutoJoinTargetType.FRESHMAN) {
            return null;
        }
        if (targetValue == null || targetValue.isBlank()) {
            throw new MyException(MyErrorCode.INVALID_INPUT);
        }
        return targetValue.trim();
    }
}
