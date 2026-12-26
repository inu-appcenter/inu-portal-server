package kr.inuappcenterportal.inuportal.domain.dataverify.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import kr.inuappcenterportal.inuportal.domain.dataverify.client.AgentVerifyClient;
import kr.inuappcenterportal.inuportal.domain.dataverify.dto.DataProposalResponseDto;
import kr.inuappcenterportal.inuportal.domain.dataverify.dto.DataVerificationTargetUpdateRequestDto;
import kr.inuappcenterportal.inuportal.domain.dataverify.dto.VerifyCallbackRequestDto;
import kr.inuappcenterportal.inuportal.domain.dataverify.enums.DataProposalAction;
import kr.inuappcenterportal.inuportal.domain.dataverify.enums.DataProposalConfidence;
import kr.inuappcenterportal.inuportal.domain.dataverify.enums.DataProposalStatus;
import kr.inuappcenterportal.inuportal.domain.dataverify.enums.DataVerifyMode;
import kr.inuappcenterportal.inuportal.domain.dataverify.handler.CampusMapVerifyHandler;
import kr.inuappcenterportal.inuportal.domain.dataverify.handler.DataVerifyHandler;
import kr.inuappcenterportal.inuportal.domain.dataverify.model.DataProposal;
import kr.inuappcenterportal.inuportal.domain.dataverify.model.DataVerificationTarget;
import kr.inuappcenterportal.inuportal.domain.dataverify.repository.DataProposalRepository;
import kr.inuappcenterportal.inuportal.domain.dataverify.repository.DataVerificationTargetRepository;
import kr.inuappcenterportal.inuportal.domain.member.model.Member;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Service
public class DataVerificationService {

    public static final String SEED_CAMPUS_MAP_TARGET_KEY = "campus_map_welfare_642";
    private static final String SEED_CAMPUS_MAP_PATTERN = "%/inu/642/subview.do";
    private static final String SEED_CAMPUS_MAP_SPECS_JSON =
            "[{\"pathPatterns\":[\"%/inu/642/subview.do\"],\"maxPages\":1},"
            + "{\"searchQueries\":[\"건물별 복지시설\",\"생협 매장\",\"복지회관\"],"
            + "\"minScore\":0.35,\"maxAgeDays\":180,\"maxPages\":4}]";
    private static final int SEED_CAMPUS_MAP_MAX_PAGES = 5;
    private static final int MAX_JOB_ID_LEN = 128;
    private static final int MAX_DEDUP_KEY_LEN = 64;
    private static final int MAX_HASH_LEN = 64;
    private static final int MAX_URL_LEN = 1024;
    private static final int MAX_CRAWLED_AT_LEN = 64;

    private final DataVerificationTargetRepository targetRepository;
    private final DataProposalRepository proposalRepository;
    private final AgentVerifyClient agentVerifyClient;
    private final ObjectMapper objectMapper;
    private final Map<String, DataVerifyHandler> handlers;

    public DataVerificationService(
            DataVerificationTargetRepository targetRepository,
            DataProposalRepository proposalRepository,
            AgentVerifyClient agentVerifyClient,
            ObjectMapper objectMapper,
            List<DataVerifyHandler> handlerList
    ) {
        this.targetRepository = targetRepository;
        this.proposalRepository = proposalRepository;
        this.agentVerifyClient = agentVerifyClient;
        this.objectMapper = objectMapper;
        this.handlers = handlerList.stream()
                .collect(Collectors.toMap(DataVerifyHandler::domain, Function.identity()));
    }

    @Transactional(readOnly = true)
    public List<DataVerificationTarget> getTargets() {
        return targetRepository.findAllByEnabledTrueOrderByIdAsc();
    }

    @Transactional
    public DataVerificationTarget seedCampusMapTarget() {
        return targetRepository.findByTargetKey(SEED_CAMPUS_MAP_TARGET_KEY)
                .orElseGet(() -> targetRepository.save(DataVerificationTarget.builder()
                        .domain(CampusMapVerifyHandler.DOMAIN)
                        .targetKey(SEED_CAMPUS_MAP_TARGET_KEY)
                        .mode(DataVerifyMode.BOTH)
                        .strategy("ENTITY_DRIVEN")
                        .rotationCursor(0L)
                        .batchSize(100)
                        .sourcePathPattern(SEED_CAMPUS_MAP_PATTERN)
                        .sourceSpecsJson(SEED_CAMPUS_MAP_SPECS_JSON)
                        .maxPages(SEED_CAMPUS_MAP_MAX_PAGES)
                        .deepVerifyEnabled(true)
                        .deepVerifyMaxItems(3)
                        .intervalDays(7)
                        .enabled(true)
                        .build()));
    }

    @Transactional(readOnly = true)
    public Page<DataProposalResponseDto> getProposals(String domain, DataProposalStatus status, int page, int size) {
        return getProposals(domain, status, null, null, null, page, size);
    }

    @Transactional(readOnly = true)
    public Page<DataProposalResponseDto> getProposals(
            String domain,
            DataProposalStatus status,
            Boolean quoteVerified,
            Boolean deepVerified,
            DataProposalConfidence confidence,
            int page,
            int size
    ) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 50);
        PageRequest pageable = PageRequest.of(safePage, safeSize);
        String normalizedDomain = (domain != null && !domain.isBlank()) ? domain.trim() : null;
        Page<DataProposal> result = proposalRepository.searchProposals(
                normalizedDomain, status, quoteVerified, deepVerified, confidence, pageable
        );
        return result.map(p -> DataProposalResponseDto.from(p, objectMapper));
    }

    @Transactional
    public DataVerificationTarget updateTarget(String targetKey, DataVerificationTargetUpdateRequestDto req) {
        if (targetKey == null || targetKey.isBlank()) {
            throw new IllegalArgumentException("targetKey는 필수입니다.");
        }
        DataVerificationTarget target = targetRepository.findByTargetKey(targetKey.trim())
                .orElseThrow(() -> new IllegalArgumentException("점검 타깃을 찾을 수 없습니다: " + targetKey));
        String validatedSpecs = null;
        if (req.getSourceSpecsJson() != null) {
            String trimmed = req.getSourceSpecsJson().trim();
            if (!trimmed.isEmpty()) {
                try {
                    List<Map<String, Object>> parsed = objectMapper.readValue(
                            trimmed, new TypeReference<List<Map<String, Object>>>() {}
                    );
                    if (parsed == null) {
                        throw new IllegalArgumentException("sourceSpecsJson은 JSON 배열이어야 합니다.");
                    }
                    validatedSpecs = trimmed;
                } catch (IllegalArgumentException e) {
                    throw e;
                } catch (Exception e) {
                    throw new IllegalArgumentException("sourceSpecsJson 형식이 올바르지 않습니다.");
                }
            } else {
                validatedSpecs = "";
            }
        }
        target.updateConfig(
                req.getStrategy(),
                req.getRotationCursor(),
                req.getBatchSize(),
                validatedSpecs,
                req.getMaxPages(),
                req.getIntervalDays(),
                req.getEnabled(),
                req.getDeepVerifyEnabled(),
                req.getDeepVerifyMaxItems()
        );
        return target;
    }

    // 외부 HTTP 호출 중 DB 커넥션을 점유하지 않도록 @Transactional을 붙이지 않는다.
    public Map<String, Object> triggerByTargetKey(String targetKey, boolean force) {
        DataVerificationTarget target = targetRepository.findByTargetKey(targetKey)
                .orElseThrow(() -> new IllegalArgumentException("점검 타깃을 찾을 수 없습니다: " + targetKey));
        return submitTarget(target, force);
    }

    public List<Map<String, Object>> triggerDueTargets(LocalDateTime now) {
        if (!agentVerifyClient.isConfigured()) {
            log.debug("data_verify skipped: agent verify client not configured");
            return List.of();
        }
        List<DataVerificationTarget> dueTargets = targetRepository.findAllByEnabledTrueOrderByIdAsc()
                .stream()
                .filter(t -> t.isDue(now))
                .toList();

        List<Map<String, Object>> results = new ArrayList<>();
        for (DataVerificationTarget target : dueTargets) {
            try {
                results.add(submitTarget(target, false));
            } catch (Exception e) {
                log.warn("data_verify_submit_failed targetKey={} error={}", target.getTargetKey(), e.getMessage());
            }
        }
        return results;
    }

    public Map<String, Object> submitTarget(DataVerificationTarget target, boolean force) {
        DataVerifyHandler handler = requireHandler(target.getDomain());
        String jobId = buildJobId(target.getTargetKey());

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("jobId", jobId);
        payload.put("domain", target.getDomain());
        payload.put("mode", target.getMode().name());
        payload.put("callbackUrl", agentVerifyClient.buildCallbackUrl());
        payload.put("itemSchema", handler.itemSchema());
        payload.put("instructions", handler.instructions());
        payload.put("idField", "id");

        Long nextCursor = null;
        if (target.isEntityDriven()) {
            int batchSize = (target.getBatchSize() != null && target.getBatchSize() > 0)
                    ? Math.min(target.getBatchSize(), 100)
                    : 100;
            long cursor = target.getRotationCursor() != null ? target.getRotationCursor() : 0L;
            List<Map<String, Object>> allItems = handler.loadCurrentItems();
            List<Map<String, Object>> batch = sliceRotationBatch(allItems, cursor, batchSize);
            nextCursor = computeNextCursor(allItems, batch, cursor);

            payload.put("strategy", "ENTITY_DRIVEN");
            attachSourcesIfConfigured(target, payload);
            payload.put("currentItems", batch);
            Map<String, Object> deepVerify = new LinkedHashMap<>();
            deepVerify.put("enabled", true);
            deepVerify.put("maxItems", Math.max(1, Math.min(batch.size(), batchSize)));
            deepVerify.put("maxTurnsPerItem", 5);
            deepVerify.put("includeUnmentionedCurrentItems", true);
            deepVerify.put("allowBrowserFallback", false);
            payload.put("deepVerify", deepVerify);
        } else {
            payload.put("strategy", "CORPUS_SOURCE");
            attachSourcesIfConfigured(target, payload);
            payload.put("lastContentHash", force ? null : target.getLastContentHash());
            payload.put("currentItems", handler.loadCurrentItems());
            if (Boolean.TRUE.equals(target.getDeepVerifyEnabled())) {
                int maxItems = target.getDeepVerifyMaxItems() != null && target.getDeepVerifyMaxItems() > 0
                        ? Math.min(target.getDeepVerifyMaxItems(), 5)
                        : 3;
                Map<String, Object> deepVerify = new LinkedHashMap<>();
                deepVerify.put("enabled", true);
                deepVerify.put("maxItems", maxItems);
                deepVerify.put("maxTurnsPerItem", 3);
                deepVerify.put("timeoutPerItemSeconds", 20.0);
                deepVerify.put("includeUnmentionedCurrentItems", true);
                deepVerify.put("allowBrowserFallback", false);
                payload.put("deepVerify", deepVerify);
            }
        }

        Map<String, Object> res = agentVerifyClient.submitVerifyJob(payload);
        if (nextCursor != null) {
            target.advanceCursor(nextCursor);
            targetRepository.save(target);
        }
        log.info("data_verify_submitted targetKey={} jobId={} strategy={} force={}",
                target.getTargetKey(), jobId, payload.get("strategy"), force);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("targetKey", target.getTargetKey());
        out.put("jobId", jobId);
        out.put("agentResponse", res);
        return out;
    }

    private List<Map<String, Object>> sliceRotationBatch(List<Map<String, Object>> allItems, long cursor, int batchSize) {
        if (allItems.isEmpty()) {
            return List.of();
        }
        List<Map<String, Object>> afterCursor = allItems.stream()
                .filter(item -> extractItemId(item) > cursor)
                .limit(batchSize)
                .toList();
        if (!afterCursor.isEmpty()) {
            return afterCursor;
        }
        // 끝까지 순환했으면 0번(처음)부터 다시 시작한다.
        return allItems.stream().limit(batchSize).toList();
    }

    private long computeNextCursor(List<Map<String, Object>> allItems, List<Map<String, Object>> batch, long prevCursor) {
        if (allItems.isEmpty() || batch.isEmpty()) {
            return 0L;
        }
        long lastInBatch = extractItemId(batch.get(batch.size() - 1));
        long maxId = extractItemId(allItems.get(allItems.size() - 1));
        if (lastInBatch >= maxId || lastInBatch <= 0L) {
            return 0L;
        }
        return lastInBatch;
    }

    private long extractItemId(Map<String, Object> item) {
        if (item == null || item.get("id") == null) {
            return 0L;
        }
        Object raw = item.get("id");
        if (raw instanceof Number num) {
            return num.longValue();
        }
        try {
            return Long.parseLong(String.valueOf(raw).trim());
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    @Transactional
    public Map<String, Object> handleCallback(VerifyCallbackRequestDto callback) {
        if (callback == null) {
            throw new IllegalArgumentException("콜백 페이로드가 비어 있습니다.");
        }
        String jobId = requireTrimmed(callback.getJobId(), "jobId", MAX_JOB_ID_LEN);
        String domain = requireTrimmed(callback.getDomain(), "domain", 64);
        String status = callback.getStatus() != null ? callback.getStatus().trim().toUpperCase() : "";

        DataVerificationTarget target = resolveTargetFromJobId(jobId);
        if (target != null && !target.getDomain().equals(domain)) {
            throw new IllegalArgumentException("콜백 domain이 타깃 domain과 일치하지 않습니다.");
        }
        LocalDateTime now = LocalDateTime.now();

        if ("FAILED".equals(status)) {
            String errDetail = truncate(callback.getErrorDetail(), 500);
            if (target != null) {
                target.recordRunResult("FAILED", errDetail, now);
            }
            log.warn("data_verify_callback_failed jobId={} domain={} detail={}",
                    jobId, domain, errDetail);
            return Map.of("ok", true, "saved", 0, "skipped", 0, "status", "FAILED");
        }

        if ("SKIPPED_UNCHANGED".equals(status)) {
            if (target != null) {
                target.markVerified(safeHash(callback.getLatestContentHash()), now);
                target.recordRunResult("SKIPPED_UNCHANGED", null, now);
            }
            return Map.of("ok", true, "saved", 0, "skipped", 0, "status", "SKIPPED_UNCHANGED");
        }

        if (!"COMPLETED".equals(status)) {
            throw new IllegalArgumentException("지원하지 않는 콜백 status입니다: " + status);
        }

        int saved = 0;
        int duplicates = 0;
        int superseded = 0;
        Set<String> seenInBatch = new HashSet<>();
        List<VerifyCallbackRequestDto.ProposalItem> items = callback.getProposals();
        if (items != null) {
            for (VerifyCallbackRequestDto.ProposalItem item : items) {
                if (item == null) {
                    continue;
                }
                String dedupKey = item.getDedupKey() != null ? item.getDedupKey().trim() : "";
                if (dedupKey.isEmpty() || dedupKey.length() > MAX_DEDUP_KEY_LEN) {
                    continue;
                }
                if (!seenInBatch.add(dedupKey) || proposalRepository.existsByDedupKey(dedupKey)) {
                    duplicates++;
                    continue;
                }
                VerifyCallbackRequestDto.EvidenceItem ev = item.getEvidence();
                if (ev == null || !isSafeHttpUrl(ev.getSourceUrl()) || isBlankOrTooLong(ev.getContentHash(), MAX_HASH_LEN)) {
                    continue;
                }
                DataProposalAction actionType = parseAction(item.getAction());
                Long targetEntityId = parseLongOrNull(item.getTargetId());
                String proposedValueJson = toJson(item.getProposedValue());

                superseded += supersedeStalePendingProposals(
                        domain,
                        jobId,
                        actionType,
                        targetEntityId,
                        item.getProposedValue(),
                        now
                );

                DataProposal proposal = DataProposal.builder()
                        .jobId(jobId)
                        .targetId(target != null ? target.getId() : null)
                        .dedupKey(dedupKey)
                        .domain(domain)
                        .actionType(actionType)
                        .targetEntityId(targetEntityId)
                        .previousValueJson(toJson(item.getPreviousValue()))
                        .proposedValueJson(proposedValueJson)
                        .sourceUrl(ev.getSourceUrl().trim())
                        .crawledAt(truncate(ev.getCrawledAt(), MAX_CRAWLED_AT_LEN))
                        .contentHash(ev.getContentHash().trim())
                        .evidenceQuote(ev.getQuote())
                        .quoteVerified(ev.getQuoteVerified())
                        .reason(truncate(item.getReason(), 500))
                        .uncertaintyNote(truncate(item.getUncertaintyNote(), 500))
                        .deepVerified(Boolean.TRUE.equals(item.getDeepVerified()))
                        .deepTraceSteps(item.getDeepTraceSteps() != null && item.getDeepTraceSteps() > 0
                                ? Math.min(item.getDeepTraceSteps(), 20)
                                : 0)
                        .deepTraceJson(item.getDeepTrace() != null && !item.getDeepTrace().isEmpty()
                                ? toJson(item.getDeepTrace().stream().limit(10).map(s -> truncate(s, 200)).toList())
                                : null)
                        .confidence(parseConfidence(item.getConfidence()))
                        .status(DataProposalStatus.PENDING)
                        .build();
                proposalRepository.save(proposal);
                saved++;
            }
        }

        if (target != null) {
            target.markVerified(safeHash(callback.getLatestContentHash()), now);
            target.recordRunResult("COMPLETED", null, now);
        }

        log.info("data_verify_callback_completed jobId={} saved={} duplicates={} superseded={}",
                jobId, saved, duplicates, superseded);
        return Map.of(
                "ok", true,
                "saved", saved,
                "duplicates", duplicates,
                "superseded", superseded,
                "status", "COMPLETED"
        );
    }

    private int supersedeStalePendingProposals(
            String domain,
            String currentJobId,
            DataProposalAction actionType,
            Long targetEntityId,
            Map<String, Object> proposedValue,
            LocalDateTime at
    ) {
        String note = truncate("새 검증 제안(" + currentJobId + ")으로 대체됨", 500);
        int count = 0;

        if (targetEntityId != null) {
            List<DataProposal> stale = proposalRepository.findByDomainAndTargetEntityIdAndStatus(
                    domain, targetEntityId, DataProposalStatus.PENDING
            );
            for (DataProposal existing : stale) {
                if (currentJobId.equals(existing.getJobId())) {
                    continue;
                }
                existing.supersede(note, at);
                count++;
            }
            return count;
        }

        if (actionType == DataProposalAction.CREATE) {
            String newName = extractNormalizedName(proposedValue);
            if (newName == null) {
                return 0;
            }
            List<DataProposal> staleCreates = proposalRepository.findByDomainAndActionTypeAndStatus(
                    domain, DataProposalAction.CREATE, DataProposalStatus.PENDING
            );
            for (DataProposal existing : staleCreates) {
                if (currentJobId.equals(existing.getJobId())) {
                    continue;
                }
                String existingName = extractNormalizedNameFromJson(existing.getProposedValueJson());
                if (newName.equals(existingName)) {
                    existing.supersede(note, at);
                    count++;
                }
            }
        }
        return count;
    }

    private String extractNormalizedNameFromJson(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            Map<String, Object> parsed = objectMapper.readValue(json, new TypeReference<Map<String, Object>>() {});
            return extractNormalizedName(parsed);
        } catch (Exception e) {
            return null;
        }
    }

    private static String extractNormalizedName(Map<String, Object> map) {
        if (map == null) {
            return null;
        }
        Object raw = map.get("name");
        if (raw == null) {
            return null;
        }
        String normalized = raw.toString().replaceAll("\\s+", "").toLowerCase();
        return normalized.isEmpty() ? null : normalized;
    }

    @Transactional
    public DataProposalResponseDto approveProposal(
            Member admin,
            Long proposalId,
            Map<String, Object> overrideValue,
            String reviewNote
    ) {
        DataProposal proposal = proposalRepository.findByIdForUpdate(proposalId)
                .orElseThrow(() -> new IllegalArgumentException("제안을 찾을 수 없습니다: " + proposalId));
        if (!proposal.isPending()) {
            throw new IllegalStateException("대기 중(PENDING) 상태의 제안만 승인할 수 있습니다.");
        }

        DataVerifyHandler handler = requireHandler(proposal.getDomain());
        handler.applyProposal(admin, proposal, overrideValue);

        proposal.approve(
                admin != null ? admin.getId() : null,
                admin != null ? admin.getNickname() : "ADMIN",
                truncate(reviewNote, 500),
                LocalDateTime.now()
        );
        return DataProposalResponseDto.from(proposal, objectMapper);
    }

    @Transactional
    public DataProposalResponseDto rejectProposal(Member admin, Long proposalId, String reviewNote) {
        DataProposal proposal = proposalRepository.findByIdForUpdate(proposalId)
                .orElseThrow(() -> new IllegalArgumentException("제안을 찾을 수 없습니다: " + proposalId));
        proposal.reject(
                admin != null ? admin.getId() : null,
                admin != null ? admin.getNickname() : "ADMIN",
                truncate(reviewNote, 500),
                LocalDateTime.now()
        );
        return DataProposalResponseDto.from(proposal, objectMapper);
    }

    private DataVerifyHandler requireHandler(String domain) {
        DataVerifyHandler handler = handlers.get(domain);
        if (handler == null) {
            throw new IllegalArgumentException("지원하지 않는 검증 도메인입니다: " + domain);
        }
        return handler;
    }

    private String buildJobId(String targetKey) {
        String shortId = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        return targetKey + "__" + shortId;
    }

    private DataVerificationTarget resolveTargetFromJobId(String jobId) {
        int sep = jobId.lastIndexOf("__");
        if (sep <= 0) {
            return null;
        }
        String targetKey = jobId.substring(0, sep);
        return targetRepository.findByTargetKey(targetKey).orElse(null);
    }

    private void attachSourcesIfConfigured(DataVerificationTarget target, Map<String, Object> payload) {
        List<Map<String, Object>> sourceSpecs = parseSourceSpecs(target.getSourceSpecsJson());
        if (!sourceSpecs.isEmpty()) {
            payload.put("sources", sourceSpecs);
            return;
        }
        List<String> pathPatterns = parseStringList(target.getSourcePathPatternsJson());
        if (pathPatterns.isEmpty() && target.getSourcePathPattern() != null && !target.getSourcePathPattern().isBlank()) {
            pathPatterns = List.of(target.getSourcePathPattern().trim());
        }
        if (pathPatterns.isEmpty()) {
            return;
        }
        List<String> keywords = parseStringList(target.getSourceKeywordsJson());
        int maxPages = target.getMaxPages() != null && target.getMaxPages() > 0
                ? Math.min(target.getMaxPages(), 20)
                : 5;

        Map<String, Object> source = new LinkedHashMap<>();
        source.put("pathPatterns", pathPatterns);
        if (!keywords.isEmpty()) {
            source.put("keywords", keywords);
        }
        source.put("maxPages", maxPages);
        payload.put("source", source);
    }

    private List<Map<String, Object>> parseSourceSpecs(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            List<Map<String, Object>> parsed = objectMapper.readValue(
                    json,
                    new TypeReference<List<Map<String, Object>>>() {}
            );
            return parsed != null ? parsed : List.of();
        } catch (Exception e) {
            log.warn("data_verify_parse_specs_failed error={}", e.getMessage());
            return List.of();
        }
    }

    private List<String> parseStringList(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            List<String> parsed = objectMapper.readValue(json, new TypeReference<List<String>>() {});
            if (parsed == null) {
                return List.of();
            }
            return parsed.stream()
                    .filter(s -> s != null && !s.isBlank())
                    .map(String::trim)
                    .distinct()
                    .toList();
        } catch (Exception e) {
            log.warn("data_verify_parse_list_failed error={}", e.getMessage());
            return List.of();
        }
    }

    private String toJson(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException("제안 값 JSON 직렬화에 실패했습니다.", e);
        }
    }

    private static boolean isSafeHttpUrl(String raw) {
        if (raw == null || raw.isBlank() || raw.trim().length() > MAX_URL_LEN) {
            return false;
        }
        try {
            URI uri = URI.create(raw.trim());
            String scheme = uri.getScheme();
            return ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))
                    && uri.getHost() != null && !uri.getHost().isBlank();
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static boolean isBlankOrTooLong(String s, int maxLen) {
        return s == null || s.isBlank() || s.trim().length() > maxLen;
    }

    private static String safeHash(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        return trimmed.length() <= 128 ? trimmed : null;
    }

    private static String requireTrimmed(String raw, String field, int maxLen) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException(field + " 값은 필수입니다.");
        }
        String trimmed = raw.trim();
        if (trimmed.length() > maxLen) {
            throw new IllegalArgumentException(field + " 길이가 상한(" + maxLen + ")을 초과했습니다.");
        }
        return trimmed;
    }

    private static DataProposalAction parseAction(String raw) {
        if (raw == null) {
            throw new IllegalArgumentException("제안 action이 비어 있습니다.");
        }
        return DataProposalAction.valueOf(raw.trim().toUpperCase());
    }

    private static DataProposalConfidence parseConfidence(String raw) {
        if (raw == null || raw.isBlank()) {
            return DataProposalConfidence.MEDIUM;
        }
        try {
            return DataProposalConfidence.valueOf(raw.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            return DataProposalConfidence.MEDIUM;
        }
    }

    private static Long parseLongOrNull(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String truncate(String s, int maxLen) {
        if (s == null) {
            return null;
        }
        String trimmed = s.trim();
        return trimmed.length() > maxLen ? trimmed.substring(0, maxLen) : trimmed;
    }
}
