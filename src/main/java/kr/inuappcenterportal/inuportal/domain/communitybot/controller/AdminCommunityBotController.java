package kr.inuappcenterportal.inuportal.domain.communitybot.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import kr.inuappcenterportal.inuportal.domain.communitybot.client.AgentCommunityBotClient;
import kr.inuappcenterportal.inuportal.domain.communitybot.dto.CommunityBotDtos.BotActivityResponse;
import kr.inuappcenterportal.inuportal.domain.communitybot.dto.CommunityBotDtos.BotAdminResponse;
import kr.inuappcenterportal.inuportal.domain.communitybot.dto.CommunityBotDtos.CreateRequest;
import kr.inuappcenterportal.inuportal.domain.communitybot.dto.CommunityBotDtos.UpdateRequest;
import kr.inuappcenterportal.inuportal.domain.communitybot.dto.CommunityPolicyDtos.PolicyOverviewResponse;
import kr.inuappcenterportal.inuportal.domain.communitybot.dto.CommunityPolicyDtos.PolicyResponse;
import kr.inuappcenterportal.inuportal.domain.communitybot.dto.CommunityPolicyDtos.UpdateFlagsRequest;
import kr.inuappcenterportal.inuportal.domain.communitybot.dto.CommunityPolicyDtos.UpdatePolicyRequest;
import kr.inuappcenterportal.inuportal.domain.communitybot.service.CommunityBotService;
import kr.inuappcenterportal.inuportal.domain.communitybot.service.CommunityPolicyService;
import kr.inuappcenterportal.inuportal.domain.member.model.Member;
import kr.inuappcenterportal.inuportal.global.dto.ResponseDto;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/admin/community-bots")
@Tag(name = "AdminCommunityBots", description = "커뮤니티 페르소나 봇 관리자 API")
public class AdminCommunityBotController {

    private final CommunityBotService communityBotService;
    private final CommunityPolicyService communityPolicyService;
    private final AgentCommunityBotClient agentCommunityBotClient;

    @Operation(summary = "커뮤니티 봇·AI 운영 정책 및 마스터 스위치 요약 조회")
    @GetMapping("/policy")
    public ResponseEntity<ResponseDto<PolicyOverviewResponse>> getPolicy() {
        return ResponseEntity.ok(ResponseDto.of(communityPolicyService.getPolicyOverview(), "커뮤니티 봇 운영 정책 조회 성공"));
    }

    @Operation(summary = "커뮤니티 봇·AI 운영 정책 수정")
    @PutMapping("/policy")
    public ResponseEntity<ResponseDto<PolicyResponse>> updatePolicy(
            @Valid @RequestBody UpdatePolicyRequest request
    ) {
        return ResponseEntity.ok(ResponseDto.of(communityPolicyService.updatePolicy(request), "커뮤니티 봇 운영 정책 저장 성공"));
    }

    @Operation(summary = "커뮤니티 봇·AI 마스터 스위치 토글")
    @PatchMapping("/flags")
    public ResponseEntity<ResponseDto<Map<String, Boolean>>> updateFlags(
            @RequestBody UpdateFlagsRequest request
    ) {
        return ResponseEntity.ok(ResponseDto.of(communityPolicyService.updateFlags(request), "커뮤니티 봇 마스터 스위치 변경 성공"));
    }

    @Operation(summary = "횃불이 AI 최근 채점·스킵·발행 로그 조회")
    @GetMapping("/ai-logs")
    public ResponseEntity<ResponseDto<List<Map<String, Object>>>> getAiLogs(
            @RequestParam(defaultValue = "30") int limit
    ) {
        return ResponseEntity.ok(ResponseDto.of(agentCommunityBotClient.getAiLogs(limit), "횃불이 AI 채점 로그 조회 성공"));
    }

    @Operation(summary = "커뮤니티 봇 목록 및 활동 집계 조회")
    @GetMapping("")
    public ResponseEntity<ResponseDto<List<BotAdminResponse>>> listBots() {
        return ResponseEntity.ok(ResponseDto.of(communityBotService.listBots(), "커뮤니티 봇 목록 조회 성공"));
    }

    @Operation(summary = "커뮤니티 봇 신규 생성")
    @PostMapping("")
    public ResponseEntity<ResponseDto<BotAdminResponse>> createBot(@Valid @RequestBody CreateRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ResponseDto.of(communityBotService.createBot(request), "커뮤니티 봇 생성 성공"));
    }

    @Operation(summary = "기본 6종 페르소나 봇 일괄 생성(멱등)")
    @PostMapping("/seed-defaults")
    public ResponseEntity<ResponseDto<List<BotAdminResponse>>> seedDefaultBots() {
        return ResponseEntity.ok(ResponseDto.of(communityBotService.seedDefaultBots(), "기본 6종 페르소나 생성 성공"));
    }

    @Operation(summary = "커뮤니티 봇 게시글 1건 즉시 실행")
    @PostMapping("/trigger-post")
    public ResponseEntity<ResponseDto<Map<String, Object>>> triggerPost(
            @RequestParam(defaultValue = "false") boolean dryRun
    ) {
        return ResponseEntity.ok(ResponseDto.of(agentCommunityBotClient.triggerPost(dryRun), "게시글 생성 실행 완료"));
    }

    @Operation(summary = "커뮤니티 봇 댓글 1건 즉시 실행")
    @PostMapping("/trigger-reply")
    public ResponseEntity<ResponseDto<Map<String, Object>>> triggerReply(
            @RequestParam(defaultValue = "false") boolean dryRun
    ) {
        return ResponseEntity.ok(ResponseDto.of(agentCommunityBotClient.triggerReply(dryRun), "댓글 생성 실행 완료"));
    }

    @Operation(summary = "횃불이 AI 자율 이슈 스캔 및 발행 실행")
    @PostMapping("/trigger-ai-curate")
    public ResponseEntity<ResponseDto<Map<String, Object>>> triggerAiCurate(
            @RequestParam(defaultValue = "false") boolean dryRun
    ) {
        return ResponseEntity.ok(ResponseDto.of(agentCommunityBotClient.triggerAiCurate(dryRun), "횃불이 AI 이슈 스캔 완료"));
    }

    @Operation(summary = "커뮤니티 봇 설정 수정")
    @PutMapping("/{botId}")
    public ResponseEntity<ResponseDto<BotAdminResponse>> updateBot(
            @PathVariable Long botId,
            @Valid @RequestBody UpdateRequest request
    ) {
        return ResponseEntity.ok(ResponseDto.of(communityBotService.updateBot(botId, request), "커뮤니티 봇 수정 성공"));
    }

    @Operation(summary = "커뮤니티 봇 개별 ON/OFF 토글")
    @PatchMapping("/{botId}/toggle")
    public ResponseEntity<ResponseDto<BotAdminResponse>> toggleBot(@PathVariable Long botId) {
        return ResponseEntity.ok(ResponseDto.of(communityBotService.toggleBot(botId), "커뮤니티 봇 상태 변경 성공"));
    }

    @Operation(summary = "커뮤니티 봇 최근 글·댓글 활동 내역 조회")
    @GetMapping("/{botId}/activity")
    public ResponseEntity<ResponseDto<BotActivityResponse>> getBotActivity(@PathVariable Long botId) {
        return ResponseEntity.ok(ResponseDto.of(communityBotService.getBotActivity(botId), "커뮤니티 봇 활동 내역 조회 성공"));
    }

    @Operation(summary = "봇이 작성한 게시글 삭제")
    @DeleteMapping("/posts/{postId}")
    public ResponseEntity<ResponseDto<Long>> deleteBotPost(
            @AuthenticationPrincipal Member admin,
            @PathVariable Long postId
    ) {
        communityBotService.deleteBotPost(admin, postId);
        return ResponseEntity.ok(ResponseDto.of(postId, "봇 게시글 삭제 성공"));
    }

    @Operation(summary = "봇이 작성한 댓글 삭제")
    @DeleteMapping("/replies/{replyId}")
    public ResponseEntity<ResponseDto<Long>> deleteBotReply(@PathVariable Long replyId) {
        communityBotService.deleteBotReply(replyId);
        return ResponseEntity.ok(ResponseDto.of(replyId, "봇 댓글 삭제 성공"));
    }
}
