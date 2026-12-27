package kr.inuappcenterportal.inuportal.domain.communitybot.controller;

import jakarta.validation.Valid;
import kr.inuappcenterportal.inuportal.domain.communitybot.dto.CommunityBotDtos.BotConfigResponse;
import kr.inuappcenterportal.inuportal.domain.communitybot.dto.CommunityBotDtos.CandidatePostResponse;
import kr.inuappcenterportal.inuportal.domain.communitybot.dto.CommunityBotDtos.InternalPostRequest;
import kr.inuappcenterportal.inuportal.domain.communitybot.dto.CommunityBotDtos.InternalReReplyRequest;
import kr.inuappcenterportal.inuportal.domain.communitybot.dto.CommunityBotDtos.InternalReplyRequest;
import kr.inuappcenterportal.inuportal.domain.communitybot.service.CommunityBotService;
import kr.inuappcenterportal.inuportal.domain.communitybot.service.CommunityPolicyService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/internal/community")
public class InternalCommunityController {

    private final CommunityBotService communityBotService;
    private final CommunityPolicyService communityPolicyService;
    private final String internalSecret;

    public InternalCommunityController(
            CommunityBotService communityBotService,
            CommunityPolicyService communityPolicyService,
            @Value("${agent.server.internal-secret:}") String internalSecret
    ) {
        this.communityBotService = communityBotService;
        this.communityPolicyService = communityPolicyService;
        this.internalSecret = internalSecret == null ? "" : internalSecret.trim();
    }

    @GetMapping("/config")
    public ResponseEntity<?> getRuntimeConfig(
            @RequestHeader(value = "X-Internal-Secret", defaultValue = "") String providedSecret
    ) {
        if (!isAuthorized(providedSecret)) {
            return unauthorized();
        }
        return ResponseEntity.ok(Map.of("ok", true, "data", communityPolicyService.buildRuntimeConfig()));
    }

    @GetMapping("/flags")
    public ResponseEntity<?> getFlags(
            @RequestHeader(value = "X-Internal-Secret", defaultValue = "") String providedSecret
    ) {
        if (!isAuthorized(providedSecret)) {
            return unauthorized();
        }
        return ResponseEntity.ok(Map.of("ok", true, "data", communityBotService.getBotFeatureFlags()));
    }

    @GetMapping("/bots")
    public ResponseEntity<?> getActiveBots(
            @RequestHeader(value = "X-Internal-Secret", defaultValue = "") String providedSecret
    ) {
        if (!isAuthorized(providedSecret)) {
            return unauthorized();
        }
        List<BotConfigResponse> bots = communityBotService.getActiveBotConfigs();
        return ResponseEntity.ok(Map.of("ok", true, "data", bots));
    }

    @GetMapping("/candidates")
    public ResponseEntity<?> getCandidates(
            @RequestHeader(value = "X-Internal-Secret", defaultValue = "") String providedSecret,
            @RequestParam(defaultValue = "3") int hours,
            @RequestParam(defaultValue = "1") int maxReplies
    ) {
        if (!isAuthorized(providedSecret)) {
            return unauthorized();
        }
        List<CandidatePostResponse> candidates = communityBotService.getReplyCandidates(hours, maxReplies);
        return ResponseEntity.ok(Map.of("ok", true, "data", candidates));
    }

    @PostMapping("/posts")
    public ResponseEntity<?> createPost(
            @RequestHeader(value = "X-Internal-Secret", defaultValue = "") String providedSecret,
            @Valid @RequestBody InternalPostRequest request
    ) throws NoSuchAlgorithmException, IOException {
        if (!isAuthorized(providedSecret)) {
            return unauthorized();
        }
        Long postId = communityBotService.createInternalPost(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("ok", true, "postId", postId));
    }

    @PostMapping("/replies")
    public ResponseEntity<?> createReply(
            @RequestHeader(value = "X-Internal-Secret", defaultValue = "") String providedSecret,
            @Valid @RequestBody InternalReplyRequest request
    ) {
        if (!isAuthorized(providedSecret)) {
            return unauthorized();
        }
        Long replyId = communityBotService.createInternalReply(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("ok", true, "replyId", replyId));
    }

    @PostMapping("/re-replies")
    public ResponseEntity<?> createReReply(
            @RequestHeader(value = "X-Internal-Secret", defaultValue = "") String providedSecret,
            @Valid @RequestBody InternalReReplyRequest request
    ) {
        if (!isAuthorized(providedSecret)) {
            return unauthorized();
        }
        Long replyId = communityBotService.createInternalReReply(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("ok", true, "replyId", replyId));
    }

    private ResponseEntity<Map<String, Object>> unauthorized() {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(Map.of("ok", false, "error", "unauthorized"));
    }

    private boolean isAuthorized(String provided) {
        if (internalSecret.isEmpty() || provided == null || provided.isEmpty()) {
            return false;
        }
        return MessageDigest.isEqual(
                internalSecret.getBytes(StandardCharsets.UTF_8),
                provided.trim().getBytes(StandardCharsets.UTF_8)
        );
    }
}
