package kr.inuappcenterportal.inuportal.domain.chat.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import kr.inuappcenterportal.inuportal.domain.chat.dto.AdminChatRoomMessageRequestDto;
import kr.inuappcenterportal.inuportal.domain.chat.dto.AdminChatRoomPresetPreviewItemDto;
import kr.inuappcenterportal.inuportal.domain.chat.dto.AdminChatRoomPresetRequestDto;
import kr.inuappcenterportal.inuportal.domain.chat.dto.AdminEligibleCountPreviewRequestDto;
import kr.inuappcenterportal.inuportal.domain.chat.dto.AdminEligibleCountPreviewResponseDto;
import kr.inuappcenterportal.inuportal.domain.chat.dto.AdminOfficialChatRoomCreateRequestDto;
import kr.inuappcenterportal.inuportal.domain.chat.dto.AdminOfficialChatRoomResponseDto;
import kr.inuappcenterportal.inuportal.domain.chat.dto.ChatMessageResponseDto;
import kr.inuappcenterportal.inuportal.domain.chat.service.ChatRoomService;
import kr.inuappcenterportal.inuportal.domain.chat.service.OfficialChatRoomService;
import kr.inuappcenterportal.inuportal.global.dto.ResponseDto;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Tag(name = "Admin ChatRoom", description = "운영자 공식/이벤트 자동참여 채팅방 관리 API")
@SecurityRequirement(name = "Auth")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/admin/chat-rooms")
public class AdminChatRoomController {

    private final OfficialChatRoomService officialChatRoomService;
    private final ChatRoomService chatRoomService;

    @Operation(summary = "공식/이벤트 자동참여 채팅방 목록 조회")
    @GetMapping
    public ResponseEntity<ResponseDto<List<AdminOfficialChatRoomResponseDto>>> getOfficialRooms() {
        return ResponseEntity.ok(ResponseDto.of(officialChatRoomService.getOfficialRooms()));
    }

    @Operation(summary = "공식/이벤트 자동참여 채팅방 단건 생성")
    @PostMapping
    public ResponseEntity<ResponseDto<OfficialChatRoomService.CreateResult>> createOfficialRoom(
            @Valid @RequestBody AdminOfficialChatRoomCreateRequestDto requestDto,
            @AuthenticationPrincipal UserDetails userDetails) {
        Long adminId = Long.parseLong(userDetails.getUsername());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ResponseDto.of(officialChatRoomService.createOfficialRoom(requestDto, adminId)));
    }

    @Operation(summary = "단건 생성 대상자 수 미리보기")
    @PostMapping("/preview-eligible-count")
    public ResponseEntity<ResponseDto<AdminEligibleCountPreviewResponseDto>> previewEligibleCount(
            @Valid @RequestBody AdminEligibleCountPreviewRequestDto requestDto) {
        return ResponseEntity.ok(ResponseDto.of(officialChatRoomService.previewEligibleCount(requestDto)));
    }

    @Operation(summary = "일괄 생성 미리보기 (DB 저장 없음)")
    @PostMapping("/presets/preview")
    public ResponseEntity<ResponseDto<List<AdminChatRoomPresetPreviewItemDto>>> previewPresetRooms(
            @Valid @RequestBody AdminChatRoomPresetRequestDto requestDto) {
        return ResponseEntity.ok(ResponseDto.of(officialChatRoomService.previewPresetRooms(requestDto)));
    }

    @Operation(summary = "신학기 프리셋 일괄 생성 (신입생/단과대/학과)")
    @PostMapping("/presets")
    public ResponseEntity<ResponseDto<OfficialChatRoomService.PresetResult>> createPresetRooms(
            @Valid @RequestBody AdminChatRoomPresetRequestDto requestDto,
            @AuthenticationPrincipal UserDetails userDetails) {
        Long adminId = Long.parseLong(userDetails.getUsername());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ResponseDto.of(officialChatRoomService.createPresetRooms(requestDto, adminId)));
    }

    @Operation(summary = "자동참여 대상자 재동기화 (LEFT/KICKED 이력 회원 제외)")
    @PostMapping("/{roomId}/sync")
    public ResponseEntity<ResponseDto<OfficialChatRoomService.SyncResult>> syncEligibleMembers(
            @PathVariable Long roomId) {
        return ResponseEntity.ok(ResponseDto.of(officialChatRoomService.syncEligibleMembers(roomId)));
    }

    @Operation(summary = "자동참여 ON/OFF 토글")
    @PatchMapping("/{roomId}/auto-join")
    public ResponseEntity<ResponseDto<Boolean>> toggleAutoJoin(@PathVariable Long roomId) {
        boolean enabled = officialChatRoomService.toggleAutoJoin(roomId);
        return ResponseEntity.ok(ResponseDto.of(enabled, enabled ? "자동참여가 켜졌습니다." : "자동참여가 꺼졌습니다."));
    }

    @Operation(summary = "공식/이벤트 채팅방 폐쇄")
    @PatchMapping("/{roomId}/close")
    public ResponseEntity<ResponseDto<Void>> closeOfficialRoom(@PathVariable Long roomId) {
        officialChatRoomService.closeOfficialRoom(roomId);
        return ResponseEntity.ok(ResponseDto.of(null, "채팅방이 폐쇄되었습니다."));
    }

    @Operation(summary = "공식 채팅방 INTIP 운영자 명의 메시지 발송")
    @PostMapping("/{roomId}/messages")
    public ResponseEntity<ResponseDto<ChatMessageResponseDto>> sendOfficialAdminMessage(
            @PathVariable Long roomId,
            @Valid @RequestBody AdminChatRoomMessageRequestDto requestDto,
            @AuthenticationPrincipal UserDetails userDetails) {
        Long adminId = Long.parseLong(userDetails.getUsername());
        ChatMessageResponseDto sent = chatRoomService.sendOfficialAdminMessage(
                roomId, requestDto.getContent(), requestDto.isPinAsNotice(), adminId);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ResponseDto.of(sent, "INTIP 운영자 명의로 메시지를 보냈습니다."));
    }
}
