package kr.inuappcenterportal.inuportal.domain.dataverify;

import com.fasterxml.jackson.databind.ObjectMapper;
import kr.inuappcenterportal.inuportal.domain.campusmap.dto.req.CampusPlaceCreateRequest;
import kr.inuappcenterportal.inuportal.domain.campusmap.dto.req.CampusPlaceUpdateRequest;
import kr.inuappcenterportal.inuportal.domain.campusmap.enums.CampusPlaceCategory;
import kr.inuappcenterportal.inuportal.domain.campusmap.enums.CampusPlaceStatus;
import kr.inuappcenterportal.inuportal.domain.campusmap.enums.CampusType;
import kr.inuappcenterportal.inuportal.domain.campusmap.model.CampusPlace;
import kr.inuappcenterportal.inuportal.domain.campusmap.model.CampusPlaceAttributeKeys;
import kr.inuappcenterportal.inuportal.domain.campusmap.repository.CampusPlaceRepository;
import kr.inuappcenterportal.inuportal.domain.campusmap.service.CampusPlaceService;
import kr.inuappcenterportal.inuportal.domain.dataverify.client.AgentVerifyClient;
import kr.inuappcenterportal.inuportal.domain.dataverify.controller.InternalDataProposalController;
import kr.inuappcenterportal.inuportal.domain.dataverify.dto.VerifyCallbackRequestDto;
import kr.inuappcenterportal.inuportal.domain.dataverify.enums.DataProposalAction;
import kr.inuappcenterportal.inuportal.domain.dataverify.enums.DataProposalStatus;
import kr.inuappcenterportal.inuportal.domain.dataverify.enums.DataVerifyMode;
import kr.inuappcenterportal.inuportal.domain.dataverify.handler.CampusMapVerifyHandler;
import kr.inuappcenterportal.inuportal.domain.dataverify.model.DataProposal;
import kr.inuappcenterportal.inuportal.domain.dataverify.model.DataVerificationTarget;
import kr.inuappcenterportal.inuportal.domain.dataverify.repository.DataProposalRepository;
import kr.inuappcenterportal.inuportal.domain.dataverify.repository.DataVerificationTargetRepository;
import kr.inuappcenterportal.inuportal.domain.dataverify.service.DataVerificationService;
import kr.inuappcenterportal.inuportal.domain.member.model.Member;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DataProposalServiceTest {

    @Mock
    private DataVerificationTargetRepository targetRepository;
    @Mock
    private DataProposalRepository proposalRepository;
    @Mock
    private AgentVerifyClient agentVerifyClient;
    @Mock
    private CampusPlaceRepository placeRepository;
    @Mock
    private CampusPlaceService campusPlaceService;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void internalCallbackRejectsInvalidSecret() {
        DataVerificationService service = new DataVerificationService(
                targetRepository, proposalRepository, agentVerifyClient, objectMapper, List.of()
        );
        InternalDataProposalController controller = new InternalDataProposalController(service, "secret-123");

        VerifyCallbackRequestDto dto = new VerifyCallbackRequestDto();
        var unauth = controller.receiveCallback("wrong-secret", dto);
        assertEquals(HttpStatus.UNAUTHORIZED, unauth.getStatusCode());

        var missing = controller.receiveCallback("", dto);
        assertEquals(HttpStatus.UNAUTHORIZED, missing.getStatusCode());
    }

    @Test
    void handleCallbackIsIdempotentByDedupKey() throws Exception {
        DataVerificationTarget target = DataVerificationTarget.builder()
                .domain("CAMPUS_MAP")
                .targetKey("campus_map_welfare_642")
                .mode(DataVerifyMode.BOTH)
                .sourcePathPattern("%/inu/642/subview.do")
                .build();
        ReflectionTestUtils.setField(target, "id", 1L);

        when(targetRepository.findByTargetKey("campus_map_welfare_642")).thenReturn(Optional.of(target));
        when(proposalRepository.existsByDedupKey("dup-key")).thenReturn(true);
        when(proposalRepository.existsByDedupKey("new-key")).thenReturn(false);

        String json = """
                {
                  "jobId": "campus_map_welfare_642__abc123",
                  "domain": "CAMPUS_MAP",
                  "status": "COMPLETED",
                  "latestContentHash": "hash-v2",
                  "proposals": [
                    {
                      "action": "UPDATE",
                      "targetId": "53",
                      "dedupKey": "dup-key",
                      "proposedValue": {"category": "CAFE", "name": "카페ING", "locationLabel": "6호관"},
                      "evidence": {"sourceUrl": "https://www.inu.ac.kr/inu/642/subview.do", "contentHash": "h", "quote": "카페ING", "quoteVerified": true},
                      "reason": "중복 테스트",
                      "confidence": "HIGH"
                    },
                    {
                      "action": "CREATE",
                      "dedupKey": "new-key",
                      "proposedValue": {"category": "CAFE", "name": "미유카페_생협", "locationLabel": "29호관 지하1층", "buildingHint": "29호관"},
                      "evidence": {"sourceUrl": "https://www.inu.ac.kr/inu/642/subview.do", "contentHash": "h", "quote": "미유카페_생협", "quoteVerified": true},
                      "reason": "신규 매장",
                      "confidence": "HIGH"
                    }
                  ]
                }
                """;
        VerifyCallbackRequestDto dto = objectMapper.readValue(json, VerifyCallbackRequestDto.class);

        DataVerificationService service = new DataVerificationService(
                targetRepository, proposalRepository, agentVerifyClient, objectMapper, List.of()
        );
        Map<String, Object> result = service.handleCallback(dto);

        assertEquals(1, result.get("saved"));
        assertEquals(1, result.get("duplicates"));
        assertEquals("hash-v2", target.getLastContentHash());
        assertNotNull(target.getLastVerifiedAt());
        verify(proposalRepository, times(1)).save(any(DataProposal.class));
    }

    @Test
    void campusMapUpdateAppliesPhoneAttributeAndEditSummary() {
        CampusPlace existing = CampusPlace.builder()
                .category(CampusPlaceCategory.CAFE)
                .campus(CampusType.SONGDO)
                .subCategory("카페")
                .name("Café Dream 도서관")
                .locationLabel("6호관")
                .latitude(37.375)
                .longitude(126.633)
                .currentVersion(1)
                .status(CampusPlaceStatus.ACTIVE)
                .build();
        ReflectionTestUtils.setField(existing, "id", 53L);

        when(placeRepository.findById(53L)).thenReturn(Optional.of(existing));

        DataProposal proposal = DataProposal.builder()
                .jobId("job-1")
                .dedupKey("k-update")
                .domain("CAMPUS_MAP")
                .actionType(DataProposalAction.UPDATE)
                .targetEntityId(53L)
                .proposedValueJson("{\"category\":\"CAFE\",\"name\":\"카페ING 도서관점\",\"locationLabel\":\"6호관 도서관\",\"roomNumber\":\"104호\",\"phone\":\"032-835-1234\",\"recommendation\":\"APPLY_PROPOSED\"}")
                .sourceUrl("https://www.inu.ac.kr/inu/642/subview.do")
                .contentHash("h1")
                .evidenceQuote("카페ING 도서관점 | 6호관 도서관 104호")
                .quoteVerified(true)
                .reason("명칭 및 호실 변경")
                .status(DataProposalStatus.PENDING)
                .build();
        ReflectionTestUtils.setField(proposal, "id", 7L);

        CampusMapVerifyHandler handler = new CampusMapVerifyHandler(placeRepository, campusPlaceService, objectMapper);
        Member admin = Member.builder().studentId("admin").roles(List.of("ROLE_ADMIN")).build();
        handler.applyProposal(admin, proposal, null);

        ArgumentCaptor<Member> authorCaptor = ArgumentCaptor.forClass(Member.class);
        ArgumentCaptor<CampusPlaceUpdateRequest> captor = ArgumentCaptor.forClass(CampusPlaceUpdateRequest.class);
        verify(campusPlaceService).updatePlace(authorCaptor.capture(), eq(53L), captor.capture());

        assertNull(authorCaptor.getValue().getId());
        assertEquals(CampusMapVerifyHandler.AI_EDITOR_NICKNAME, authorCaptor.getValue().getNickname());

        CampusPlaceUpdateRequest req = captor.getValue();
        assertEquals("카페ING 도서관점", req.getName());
        assertEquals("104호", req.getRoomNumber());
        assertEquals("032-835-1234", req.getAttributes().get(CampusPlaceAttributeKeys.PHONE));
        assertFalse(req.getAttributes().containsKey(CampusMapVerifyHandler.RECOMMENDATION_FIELD));
        assertTrue(req.getEditSummary().contains("https://www.inu.ac.kr/inu/642/subview.do"));
    }

    @Test
    void campusMapCreateInheritsBuildingCoordinatesAndRejectsUnknownBuilding() {
        CampusPlace building29 = CampusPlace.builder()
                .category(CampusPlaceCategory.BUILDING)
                .campus(CampusType.SONGDO)
                .name("생명과학기술대학")
                .locationLabel("29호관")
                .latitude(37.3761)
                .longitude(126.6345)
                .currentVersion(1)
                .status(CampusPlaceStatus.ACTIVE)
                .build();
        when(placeRepository.findAllByStatusOrderByIdAsc(CampusPlaceStatus.ACTIVE))
                .thenReturn(List.of(building29));

        DataProposal matched = DataProposal.builder()
                .jobId("job-2")
                .dedupKey("k-create-1")
                .domain("CAMPUS_MAP")
                .actionType(DataProposalAction.CREATE)
                .proposedValueJson("{\"category\":\"CAFE\",\"name\":\"미유카페_생협\",\"locationLabel\":\"29호관 지하1층\",\"phone\":\"835-4127\",\"buildingHint\":\"29호관\"}")
                .sourceUrl("https://www.inu.ac.kr/inu/642/subview.do")
                .contentHash("h2")
                .evidenceQuote("미유카페_생협 | 29호관 생명과학기술대학 지하1층 | 835-4127")
                .quoteVerified(true)
                .reason("신규 매장")
                .build();
        ReflectionTestUtils.setField(matched, "id", 8L);

        CampusMapVerifyHandler handler = new CampusMapVerifyHandler(placeRepository, campusPlaceService, objectMapper);
        Member admin = Member.builder().studentId("admin").roles(List.of("ROLE_ADMIN")).build();
        handler.applyProposal(admin, matched, null);

        ArgumentCaptor<Member> authorCaptor = ArgumentCaptor.forClass(Member.class);
        ArgumentCaptor<CampusPlaceCreateRequest> captor = ArgumentCaptor.forClass(CampusPlaceCreateRequest.class);
        verify(campusPlaceService).createPlace(authorCaptor.capture(), captor.capture());
        assertNull(authorCaptor.getValue().getId());
        assertEquals(CampusMapVerifyHandler.AI_EDITOR_NICKNAME, authorCaptor.getValue().getNickname());
        assertEquals(37.3761, captor.getValue().getLatitude());
        assertEquals(126.6345, captor.getValue().getLongitude());
        assertEquals("835-4127", captor.getValue().getAttributes().get(CampusPlaceAttributeKeys.PHONE));

        DataProposal unmatched = DataProposal.builder()
                .jobId("job-3")
                .dedupKey("k-create-2")
                .domain("CAMPUS_MAP")
                .actionType(DataProposalAction.CREATE)
                .proposedValueJson("{\"category\":\"CAFE\",\"name\":\"미지카페\",\"locationLabel\":\"999호관\",\"buildingHint\":\"999호관\"}")
                .sourceUrl("https://www.inu.ac.kr/inu/642/subview.do")
                .contentHash("h3")
                .evidenceQuote("미지카페")
                .quoteVerified(false)
                .reason("건물 미매칭")
                .build();
        ReflectionTestUtils.setField(unmatched, "id", 9L);

        assertThrows(IllegalArgumentException.class, () -> handler.applyProposal(admin, unmatched, null));
    }

    @Test
    void rejectAndDoubleApproveAreGuarded() {
        DataProposal proposal = DataProposal.builder()
                .jobId("job-4")
                .dedupKey("k-reject")
                .domain("CAMPUS_MAP")
                .actionType(DataProposalAction.UPDATE)
                .targetEntityId(53L)
                .sourceUrl("https://www.inu.ac.kr/inu/642/subview.do")
                .contentHash("h4")
                .evidenceQuote("원문")
                .quoteVerified(true)
                .reason("테스트")
                .status(DataProposalStatus.PENDING)
                .build();
        ReflectionTestUtils.setField(proposal, "id", 10L);
        when(proposalRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(proposal));

        DataVerificationService service = new DataVerificationService(
                targetRepository, proposalRepository, agentVerifyClient, objectMapper, List.of()
        );
        Member admin = Member.builder().studentId("admin").roles(List.of("ROLE_ADMIN")).build();
        var rejected = service.rejectProposal(admin, 10L, "오탐");

        assertEquals(DataProposalStatus.REJECTED, rejected.getStatus());
        assertEquals("오탐", rejected.getReviewNote());
        assertThrows(IllegalStateException.class, () -> service.approveProposal(admin, 10L, null, "재승인"));
        verifyNoInteractions(campusPlaceService);
    }

    @Test
    void approveProposalAppliesHandlerAndMarksApproved() {
        DataProposal proposal = DataProposal.builder()
                .jobId("job-5")
                .dedupKey("k-approve")
                .domain("CAMPUS_MAP")
                .actionType(DataProposalAction.UPDATE)
                .targetEntityId(53L)
                .proposedValueJson("{\"category\":\"CAFE\",\"name\":\"카페ING\",\"locationLabel\":\"6호관\"}")
                .sourceUrl("https://www.inu.ac.kr/inu/642/subview.do")
                .contentHash("h5")
                .evidenceQuote("카페ING")
                .quoteVerified(true)
                .reason("변경")
                .status(DataProposalStatus.PENDING)
                .build();
        ReflectionTestUtils.setField(proposal, "id", 11L);
        when(proposalRepository.findByIdForUpdate(11L)).thenReturn(Optional.of(proposal));

        CampusPlace existing = CampusPlace.builder()
                .category(CampusPlaceCategory.CAFE)
                .campus(CampusType.SONGDO)
                .name("Café Dream")
                .locationLabel("6호관")
                .latitude(37.375)
                .longitude(126.633)
                .currentVersion(1)
                .status(CampusPlaceStatus.ACTIVE)
                .build();
        ReflectionTestUtils.setField(existing, "id", 53L);
        when(placeRepository.findById(53L)).thenReturn(Optional.of(existing));

        CampusMapVerifyHandler handler = new CampusMapVerifyHandler(placeRepository, campusPlaceService, objectMapper);
        DataVerificationService service = new DataVerificationService(
                targetRepository, proposalRepository, agentVerifyClient, objectMapper, List.of(handler)
        );
        Member admin = Member.builder().studentId("admin").roles(List.of("ROLE_ADMIN")).build();

        var approved = service.approveProposal(admin, 11L, null, "확인 완료");
        assertEquals(DataProposalStatus.APPROVED, approved.getStatus());
        assertEquals("admin", approved.getReviewedByNickname());
        assertEquals("확인 완료", approved.getReviewNote());
        assertNotNull(approved.getReviewedAt());
        ArgumentCaptor<Member> authorCaptor = ArgumentCaptor.forClass(Member.class);
        verify(campusPlaceService).updatePlace(authorCaptor.capture(), eq(53L), any(CampusPlaceUpdateRequest.class));
        assertEquals(CampusMapVerifyHandler.AI_EDITOR_NICKNAME, authorCaptor.getValue().getNickname());
    }

    @Test
    void handleCallbackDeduplicatesWithinBatchAndRejectsUnsafeUrlAndDomainMismatch() throws Exception {
        DataVerificationTarget target = DataVerificationTarget.builder()
                .domain("CAMPUS_MAP")
                .targetKey("campus_map__custom")
                .mode(DataVerifyMode.BOTH)
                .sourcePathPattern("%/inu/642/subview.do")
                .build();
        when(targetRepository.findByTargetKey("campus_map__custom")).thenReturn(Optional.of(target));
        when(proposalRepository.existsByDedupKey("same-in-batch")).thenReturn(false);
        when(proposalRepository.existsByDedupKey("bad-url-key")).thenReturn(false);

        String json = """
                {
                  "jobId": "campus_map__custom__abc123",
                  "domain": "CAMPUS_MAP",
                  "status": "COMPLETED",
                  "latestContentHash": "hash-v3",
                  "proposals": [
                    {
                      "action": "CREATE",
                      "dedupKey": "same-in-batch",
                      "proposedValue": {"category": "CAFE", "name": "A", "locationLabel": "1호관"},
                      "evidence": {"sourceUrl": "https://www.inu.ac.kr/inu/642/subview.do", "contentHash": "h", "quote": "A", "quoteVerified": true},
                      "reason": "1차",
                      "confidence": "HIGH"
                    },
                    {
                      "action": "CREATE",
                      "dedupKey": "same-in-batch",
                      "proposedValue": {"category": "CAFE", "name": "A", "locationLabel": "1호관"},
                      "evidence": {"sourceUrl": "https://www.inu.ac.kr/inu/642/subview.do", "contentHash": "h", "quote": "A", "quoteVerified": true},
                      "reason": "배치 중복",
                      "confidence": "HIGH"
                    },
                    {
                      "action": "CREATE",
                      "dedupKey": "bad-url-key",
                      "proposedValue": {"category": "CAFE", "name": "B", "locationLabel": "1호관"},
                      "evidence": {"sourceUrl": "javascript:alert(1)", "contentHash": "h", "quote": "B", "quoteVerified": true},
                      "reason": "위험 URL",
                      "confidence": "HIGH"
                    }
                  ]
                }
                """;
        VerifyCallbackRequestDto dto = objectMapper.readValue(json, VerifyCallbackRequestDto.class);
        DataVerificationService service = new DataVerificationService(
                targetRepository, proposalRepository, agentVerifyClient, objectMapper, List.of()
        );
        Map<String, Object> result = service.handleCallback(dto);
        assertEquals(1, result.get("saved"));
        assertEquals(1, result.get("duplicates"));

        String mismatchJson = """
                {"jobId": "campus_map__custom__abc123", "domain": "OTHER_DOMAIN", "status": "SKIPPED_UNCHANGED"}
                """;
        VerifyCallbackRequestDto mismatchDto = objectMapper.readValue(mismatchJson, VerifyCallbackRequestDto.class);
        assertThrows(IllegalArgumentException.class, () -> service.handleCallback(mismatchDto));
    }

    @Test
    void campusMapHandlerRejectsInvalidCategoryAndCoordinates() {
        CampusMapVerifyHandler handler = new CampusMapVerifyHandler(placeRepository, campusPlaceService, objectMapper);
        Member admin = Member.builder().studentId("admin").roles(List.of("ROLE_ADMIN")).build();

        DataProposal badCategory = DataProposal.builder()
                .jobId("j1").dedupKey("k-bad-cat").domain("CAMPUS_MAP").actionType(DataProposalAction.CREATE)
                .proposedValueJson("{\"category\":\"INVALID\",\"name\":\"X\",\"locationLabel\":\"1호관\"}")
                .sourceUrl("https://www.inu.ac.kr/inu/642/subview.do").contentHash("h").evidenceQuote("X").quoteVerified(true).reason("r")
                .build();
        assertThrows(IllegalArgumentException.class, () -> handler.applyProposal(admin, badCategory, null));

        DataProposal badCoord = DataProposal.builder()
                .jobId("j2").dedupKey("k-bad-coord").domain("CAMPUS_MAP").actionType(DataProposalAction.CREATE)
                .proposedValueJson("{\"category\":\"CAFE\",\"name\":\"X\",\"locationLabel\":\"1호관\"}")
                .sourceUrl("https://www.inu.ac.kr/inu/642/subview.do").contentHash("h").evidenceQuote("X").quoteVerified(true).reason("r")
                .build();
        assertThrows(IllegalArgumentException.class,
                () -> handler.applyProposal(admin, badCoord, Map.of("latitude", 999.0, "longitude", 126.6)));
    }

    @Test
    void triggerDueTargetsIsolatesFailurePerTarget() {
        DataVerificationTarget t1 = DataVerificationTarget.builder()
                .domain("CAMPUS_MAP").targetKey("t1").mode(DataVerifyMode.BOTH).sourcePathPattern("%/1").build();
        DataVerificationTarget t2 = DataVerificationTarget.builder()
                .domain("CAMPUS_MAP").targetKey("t2").mode(DataVerifyMode.BOTH).sourcePathPattern("%/2").build();

        when(agentVerifyClient.isConfigured()).thenReturn(true);
        when(agentVerifyClient.buildCallbackUrl()).thenReturn("http://localhost:8080/internal/data-proposals/callback");
        when(targetRepository.findAllByEnabledTrueOrderByIdAsc()).thenReturn(List.of(t1, t2));
        when(agentVerifyClient.submitVerifyJob(any()))
                .thenThrow(new RuntimeException("timeout"))
                .thenReturn(Map.of("status", "ACCEPTED"));

        CampusMapVerifyHandler handler = new CampusMapVerifyHandler(placeRepository, campusPlaceService, objectMapper);
        when(placeRepository.findAllByStatusOrderByIdAsc(CampusPlaceStatus.ACTIVE)).thenReturn(List.of());

        DataVerificationService service = new DataVerificationService(
                targetRepository, proposalRepository, agentVerifyClient, objectMapper, List.of(handler)
        );
        var results = service.triggerDueTargets(java.time.LocalDateTime.now());
        assertEquals(1, results.size());
        assertEquals("t2", results.get(0).get("targetKey"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void submitTargetSupportsMultiSourceWithLegacyFallback() {
        CampusMapVerifyHandler handler = new CampusMapVerifyHandler(placeRepository, campusPlaceService, objectMapper);
        when(placeRepository.findAllByStatusOrderByIdAsc(CampusPlaceStatus.ACTIVE)).thenReturn(List.of());
        when(agentVerifyClient.buildCallbackUrl()).thenReturn("http://localhost:8080/internal/data-proposals/callback");
        when(agentVerifyClient.submitVerifyJob(any())).thenReturn(Map.of("status", "ACCEPTED"));

        DataVerificationService service = new DataVerificationService(
                targetRepository, proposalRepository, agentVerifyClient, objectMapper, List.of(handler)
        );

        // 다중 출처 설정 시 sourcePathPatternsJson, sourceKeywordsJson, maxPages가 그대로 전달됨
        DataVerificationTarget multi = DataVerificationTarget.builder()
                .domain("CAMPUS_MAP")
                .targetKey("campus_multi")
                .mode(DataVerifyMode.BOTH)
                .sourcePathPattern("%/inu/642/subview.do")
                .sourcePathPatternsJson("[\"%/inu/642/subview.do\",\"%/bbs/ui/%artclView.do%\"]")
                .sourceKeywordsJson("[\"입점\",\"폐점\"]")
                .maxPages(12)
                .build();
        service.submitTarget(multi, false);

        // 기존 단일 sourcePathPattern만 있는 타깃 하위 호환
        DataVerificationTarget legacy = DataVerificationTarget.builder()
                .domain("CAMPUS_MAP")
                .targetKey("campus_legacy")
                .mode(DataVerifyMode.BOTH)
                .sourcePathPattern("%/inu/642/subview.do")
                .build();
        service.submitTarget(legacy, false);

        ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);
        verify(agentVerifyClient, times(2)).submitVerifyJob(captor.capture());

        Map<String, Object> multiSource = (Map<String, Object>) captor.getAllValues().get(0).get("source");
        assertEquals(List.of("%/inu/642/subview.do", "%/bbs/ui/%artclView.do%"), multiSource.get("pathPatterns"));
        assertEquals(List.of("입점", "폐점"), multiSource.get("keywords"));
        assertEquals(12, multiSource.get("maxPages"));

        Map<String, Object> legacySource = (Map<String, Object>) captor.getAllValues().get(1).get("source");
        assertEquals(List.of("%/inu/642/subview.do"), legacySource.get("pathPatterns"));
        assertNull(legacySource.get("keywords"));
        assertEquals(5, legacySource.get("maxPages"));

        // itemSchema에 recommendation 필드가 필수 enum으로 포함됨
        Map<String, Object> schema = handler.itemSchema();
        List<String> required = (List<String>) schema.get("required");
        assertTrue(required.contains(CampusMapVerifyHandler.RECOMMENDATION_FIELD));
    }

    @Test
    @SuppressWarnings("unchecked")
    void submitTargetUsesSourceSpecsJsonAsSources() {
        CampusMapVerifyHandler handler = new CampusMapVerifyHandler(placeRepository, campusPlaceService, objectMapper);
        when(placeRepository.findAllByStatusOrderByIdAsc(CampusPlaceStatus.ACTIVE)).thenReturn(List.of());
        when(agentVerifyClient.buildCallbackUrl()).thenReturn("http://localhost:8080/internal/data-proposals/callback");
        when(agentVerifyClient.submitVerifyJob(any())).thenReturn(Map.of("status", "ACCEPTED"));

        DataVerificationService service = new DataVerificationService(
                targetRepository, proposalRepository, agentVerifyClient, objectMapper, List.of(handler)
        );

        DataVerificationTarget target = DataVerificationTarget.builder()
                .domain("CAMPUS_MAP")
                .targetKey("campus_specs")
                .mode(DataVerifyMode.BOTH)
                .sourcePathPattern("%/inu/642/subview.do")
                .sourceSpecsJson("[{\"pathPatterns\":[\"%/inu/642/subview.do\"],\"maxPages\":1},{\"pathPatterns\":[\"%/bbs/%artclView.do%\"],\"keywords\":[\"입점\",\"폐점\"],\"maxPages\":3}]")
                .build();
        service.submitTarget(target, false);

        ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);
        verify(agentVerifyClient).submitVerifyJob(captor.capture());

        Map<String, Object> sent = captor.getValue();
        assertNull(sent.get("source"));
        List<Map<String, Object>> sources = (List<Map<String, Object>>) sent.get("sources");
        assertEquals(2, sources.size());
        assertEquals(1, sources.get(0).get("maxPages"));
        assertEquals(List.of("입점", "폐점"), sources.get(1).get("keywords"));
        assertEquals(3, sources.get(1).get("maxPages"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void seedCampusMapTargetUsesEntityDrivenRotation() {
        when(targetRepository.findByTargetKey(DataVerificationService.SEED_CAMPUS_MAP_TARGET_KEY))
                .thenReturn(Optional.empty());
        when(targetRepository.save(any(DataVerificationTarget.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        CampusPlace building = CampusPlace.builder().category(CampusPlaceCategory.BUILDING).campus(CampusType.SONGDO).name("1호관").locationLabel("1호관").latitude(37.37).longitude(126.63).build();
        CampusPlace p1 = CampusPlace.builder().category(CampusPlaceCategory.ETC).campus(CampusType.SONGDO).name("편의시설").locationLabel("1호관").latitude(37.37).longitude(126.63).build();
        CampusPlace p2 = CampusPlace.builder().category(CampusPlaceCategory.CAFE).campus(CampusType.SONGDO).name("카페").locationLabel("11호관").latitude(37.37).longitude(126.63).build();
        CampusPlace p3 = CampusPlace.builder().category(CampusPlaceCategory.RESTROOM).campus(CampusType.SONGDO).name("휴게실").locationLabel("7호관").latitude(37.37).longitude(126.63).build();
        ReflectionTestUtils.setField(building, "id", 5L);
        ReflectionTestUtils.setField(p1, "id", 10L);
        ReflectionTestUtils.setField(p2, "id", 20L);
        ReflectionTestUtils.setField(p3, "id", 30L);

        CampusMapVerifyHandler handler = new CampusMapVerifyHandler(placeRepository, campusPlaceService, objectMapper);
        when(placeRepository.findAllByStatusOrderByIdAsc(CampusPlaceStatus.ACTIVE)).thenReturn(List.of(building, p1, p2, p3));
        when(agentVerifyClient.buildCallbackUrl()).thenReturn("https://portal.inuappcenter.kr/internal/data-proposals/callback");
        ArgumentCaptor<Map<String, Object>> payloadCaptor = ArgumentCaptor.forClass(Map.class);
        when(agentVerifyClient.submitVerifyJob(payloadCaptor.capture())).thenReturn(Map.of("status", "ACCEPTED"));

        DataVerificationService service = new DataVerificationService(
                targetRepository, proposalRepository, agentVerifyClient, objectMapper, List.of(handler)
        );
        DataVerificationTarget seeded = service.seedCampusMapTarget();
        seeded.updateConfig("ENTITY_DRIVEN", 0L, 2, null, null, 1, true, true, 2);
        service.submitTarget(seeded, false);

        Map<String, Object> sent = payloadCaptor.getValue();
        assertEquals("ENTITY_DRIVEN", sent.get("strategy"));
        assertNotNull(sent.get("sources"));
        assertNull(sent.get("source"));
        List<Map<String, Object>> items = (List<Map<String, Object>>) sent.get("currentItems");
        assertEquals(2, items.size());
        assertEquals(20L, seeded.getRotationCursor());

        Map<String, Object> deepVerify = (Map<String, Object>) sent.get("deepVerify");
        assertNotNull(deepVerify);
        assertEquals(Boolean.TRUE, deepVerify.get("enabled"));
        assertEquals(2, deepVerify.get("maxItems"));
        assertNull(deepVerify.get("timeoutPerItemSeconds"));

        // 다음 호출 시 커서(20) 이후의 p3(30)만 전송하고, 끝 도달 후 0으로 리셋된다.
        service.submitTarget(seeded, false);
        Map<String, Object> secondSent = payloadCaptor.getValue();
        List<Map<String, Object>> secondItems = (List<Map<String, Object>>) secondSent.get("currentItems");
        assertEquals(1, secondItems.size());
        assertEquals(30L, ((Number) secondItems.get(0).get("id")).longValue());
        assertEquals(0L, seeded.getRotationCursor());
    }

    @Test
    @SuppressWarnings("unchecked")
    void submitTargetOmitsDeepVerifyWhenDisabled() {
        CampusMapVerifyHandler handler = new CampusMapVerifyHandler(placeRepository, campusPlaceService, objectMapper);
        when(placeRepository.findAllByStatusOrderByIdAsc(CampusPlaceStatus.ACTIVE)).thenReturn(List.of());
        when(agentVerifyClient.buildCallbackUrl()).thenReturn("https://portal.inuappcenter.kr/internal/data-proposals/callback");
        ArgumentCaptor<Map<String, Object>> payloadCaptor = ArgumentCaptor.forClass(Map.class);
        when(agentVerifyClient.submitVerifyJob(payloadCaptor.capture())).thenReturn(Map.of("status", "ACCEPTED"));

        DataVerificationService service = new DataVerificationService(
                targetRepository, proposalRepository, agentVerifyClient, objectMapper, List.of(handler)
        );
        DataVerificationTarget target = DataVerificationTarget.builder()
                .domain("CAMPUS_MAP")
                .targetKey("campus_map_no_deep")
                .mode(DataVerifyMode.BOTH)
                .sourcePathPattern("%/inu/642/subview.do")
                .deepVerifyEnabled(false)
                .build();
        service.submitTarget(target, false);

        assertNull(payloadCaptor.getValue().get("deepVerify"));
    }

    @Test
    void callbackIgnoresUnknownDeepVerifyFieldsSafely() throws Exception {
        String json = """
                {
                  "jobId": "campus_map_welfare_642__xyz",
                  "domain": "CAMPUS_MAP",
                  "status": "COMPLETED",
                  "latestContentHash": "hash-deep",
                  "proposals": [
                    {
                      "action": "UPDATE",
                      "targetId": "53",
                      "dedupKey": "deep-key-1",
                      "deepVerified": true,
                      "deepTraceSteps": 3,
                      "proposedValue": {"category": "CAFE", "name": "카페ING", "locationLabel": "6호관"},
                      "evidence": {"sourceUrl": "https://www.inu.ac.kr/inu/642/subview.do", "contentHash": "h", "quote": "카페ING", "quoteVerified": true},
                      "reason": "심층 검증 완료",
                      "confidence": "HIGH"
                    }
                  ]
                }
                """;
        VerifyCallbackRequestDto dto = objectMapper.readValue(json, VerifyCallbackRequestDto.class);
        assertEquals("COMPLETED", dto.getStatus());
        assertEquals(1, dto.getProposals().size());
    }

    @Test
    void handleCallbackPersistsDeepVerifyMetadataAndRunStatus() throws Exception {
        DataVerificationTarget target = DataVerificationTarget.builder()
                .domain("CAMPUS_MAP")
                .targetKey("campus_map_welfare_642")
                .mode(DataVerifyMode.BOTH)
                .sourcePathPattern("%/inu/642/subview.do")
                .build();
        when(targetRepository.findByTargetKey("campus_map_welfare_642")).thenReturn(Optional.of(target));
        when(proposalRepository.existsByDedupKey("deep-meta-1")).thenReturn(false);

        ArgumentCaptor<DataProposal> savedCaptor = ArgumentCaptor.forClass(DataProposal.class);
        String json = """
                {
                  "jobId": "campus_map_welfare_642__meta",
                  "domain": "CAMPUS_MAP",
                  "status": "COMPLETED",
                  "latestContentHash": "hash-meta",
                  "proposals": [
                    {
                      "action": "UPDATE",
                      "targetId": "61",
                      "dedupKey": "deep-meta-1",
                      "deepVerified": true,
                      "deepTraceSteps": 2,
                      "deepTrace": ["검색: 쿱스켓 (1건)", "조회: https://trade.inu.ac.kr/inu/642/subview.do", "판정: UPDATE"],
                      "proposedValue": {"category": "CONVENIENCE_STORE", "name": "쿱스켓", "locationLabel": "11호관"},
                      "evidence": {"sourceUrl": "https://trade.inu.ac.kr/inu/642/subview.do", "contentHash": "h", "quote": "쿱스켓", "quoteVerified": true},
                      "reason": "상호 변경 확인",
                      "uncertaintyNote": "운영시간은 별도 확인 필요",
                      "confidence": "HIGH"
                    }
                  ]
                }
                """;
        VerifyCallbackRequestDto dto = objectMapper.readValue(json, VerifyCallbackRequestDto.class);
        DataVerificationService service = new DataVerificationService(
                targetRepository, proposalRepository, agentVerifyClient, objectMapper, List.of()
        );
        service.handleCallback(dto);

        verify(proposalRepository).save(savedCaptor.capture());
        DataProposal saved = savedCaptor.getValue();
        assertEquals(Boolean.TRUE, saved.getDeepVerified());
        assertEquals(2, saved.getDeepTraceSteps());
        assertEquals("운영시간은 별도 확인 필요", saved.getUncertaintyNote());
        assertNotNull(saved.getDeepTraceJson());
        assertEquals("COMPLETED", target.getLastRunStatus());
        assertNotNull(target.getLastRunAt());
    }

    @Test
    void handleFailedCallbackRecordsFailureOnTarget() throws Exception {
        DataVerificationTarget target = DataVerificationTarget.builder()
                .domain("CAMPUS_MAP")
                .targetKey("campus_map_welfare_642")
                .mode(DataVerifyMode.BOTH)
                .sourcePathPattern("%/inu/642/subview.do")
                .build();
        when(targetRepository.findByTargetKey("campus_map_welfare_642")).thenReturn(Optional.of(target));

        String json = """
                {
                  "jobId": "campus_map_welfare_642__fail",
                  "domain": "CAMPUS_MAP",
                  "status": "FAILED",
                  "errorDetail": "타임아웃 초과"
                }
                """;
        VerifyCallbackRequestDto dto = objectMapper.readValue(json, VerifyCallbackRequestDto.class);
        DataVerificationService service = new DataVerificationService(
                targetRepository, proposalRepository, agentVerifyClient, objectMapper, List.of()
        );
        service.handleCallback(dto);

        assertEquals("FAILED", target.getLastRunStatus());
        assertEquals("타임아웃 초과", target.getLastErrorDetail());
        assertNotNull(target.getLastRunAt());
    }

    @Test
    void updateTargetValidatesJsonAndUpdatesConfig() {
        DataVerificationTarget target = DataVerificationTarget.builder()
                .domain("CAMPUS_MAP")
                .targetKey("campus_map_welfare_642")
                .mode(DataVerifyMode.BOTH)
                .sourcePathPattern("%/inu/642/subview.do")
                .build();
        when(targetRepository.findByTargetKey("campus_map_welfare_642")).thenReturn(Optional.of(target));

        DataVerificationService service = new DataVerificationService(
                targetRepository, proposalRepository, agentVerifyClient, objectMapper, List.of()
        );

        var badReq = new kr.inuappcenterportal.inuportal.domain.dataverify.dto.DataVerificationTargetUpdateRequestDto();
        ReflectionTestUtils.setField(badReq, "sourceSpecsJson", "{not-an-array}");
        assertThrows(IllegalArgumentException.class, () -> service.updateTarget("campus_map_welfare_642", badReq));

        var okReq = new kr.inuappcenterportal.inuportal.domain.dataverify.dto.DataVerificationTargetUpdateRequestDto();
        ReflectionTestUtils.setField(okReq, "sourceSpecsJson", "[{\"searchQueries\":[\"복지회관\"],\"minScore\":0.35,\"maxPages\":3}]");
        ReflectionTestUtils.setField(okReq, "deepVerifyEnabled", true);
        ReflectionTestUtils.setField(okReq, "deepVerifyMaxItems", 4);
        ReflectionTestUtils.setField(okReq, "intervalDays", 3);

        var updated = service.updateTarget("campus_map_welfare_642", okReq);
        assertEquals(Boolean.TRUE, updated.getDeepVerifyEnabled());
        assertEquals(4, updated.getDeepVerifyMaxItems());
        assertEquals(3, updated.getIntervalDays());
    }

    @Test
    void handleCallbackSupersedesOldPendingUpdateForSameEntityButNotSameJob() throws Exception {
        DataVerificationTarget target = DataVerificationTarget.builder()
                .domain("CAMPUS_MAP")
                .targetKey("campus_map_welfare_642")
                .mode(DataVerifyMode.BOTH)
                .sourcePathPattern("%/inu/642/subview.do")
                .build();
        when(targetRepository.findByTargetKey("campus_map_welfare_642")).thenReturn(Optional.of(target));
        when(proposalRepository.existsByDedupKey("new-hash-key")).thenReturn(false);

        DataProposal oldPending = DataProposal.builder()
                .jobId("campus_map_welfare_642__old")
                .dedupKey("old-hash-key")
                .domain("CAMPUS_MAP")
                .actionType(DataProposalAction.UPDATE)
                .targetEntityId(61L)
                .sourceUrl("https://www.inu.ac.kr/inu/642/subview.do")
                .contentHash("h-old")
                .evidenceQuote("CU 복지회관점")
                .quoteVerified(true)
                .reason("이전 제안")
                .status(DataProposalStatus.PENDING)
                .build();
        DataProposal sameJobPending = DataProposal.builder()
                .jobId("campus_map_welfare_642__new")
                .dedupKey("same-job-key")
                .domain("CAMPUS_MAP")
                .actionType(DataProposalAction.UPDATE)
                .targetEntityId(61L)
                .sourceUrl("https://www.inu.ac.kr/inu/642/subview.do")
                .contentHash("h-new")
                .evidenceQuote("쿱스켓")
                .quoteVerified(true)
                .reason("같은 잡 제안")
                .status(DataProposalStatus.PENDING)
                .build();

        when(proposalRepository.findByDomainAndTargetEntityIdAndStatus(
                "CAMPUS_MAP", 61L, DataProposalStatus.PENDING
        )).thenReturn(List.of(oldPending, sameJobPending));

        String json = """
                {
                  "jobId": "campus_map_welfare_642__new",
                  "domain": "CAMPUS_MAP",
                  "status": "COMPLETED",
                  "latestContentHash": "hash-v3",
                  "proposals": [
                    {
                      "action": "UPDATE",
                      "targetId": "61",
                      "dedupKey": "new-hash-key",
                      "proposedValue": {"category": "CONVENIENCE_STORE", "name": "쿱스켓", "locationLabel": "11호관"},
                      "evidence": {"sourceUrl": "https://www.inu.ac.kr/inu/642/subview.do", "contentHash": "h-new", "quote": "쿱스켓", "quoteVerified": true},
                      "reason": "갱신 제안",
                      "confidence": "HIGH"
                    }
                  ]
                }
                """;
        VerifyCallbackRequestDto dto = objectMapper.readValue(json, VerifyCallbackRequestDto.class);
        DataVerificationService service = new DataVerificationService(
                targetRepository, proposalRepository, agentVerifyClient, objectMapper, List.of()
        );
        Map<String, Object> result = service.handleCallback(dto);

        assertEquals(1, result.get("saved"));
        assertEquals(1, result.get("superseded"));
        assertEquals(DataProposalStatus.SUPERSEDED, oldPending.getStatus());
        assertEquals(DataProposalStatus.PENDING, sameJobPending.getStatus());
        assertNotNull(oldPending.getReviewedAt());
    }

    @Test
    void handleCallbackSupersedesOnlyMatchingNameCreatePending() throws Exception {
        DataVerificationTarget target = DataVerificationTarget.builder()
                .domain("CAMPUS_MAP")
                .targetKey("campus_map_welfare_642")
                .mode(DataVerifyMode.BOTH)
                .sourcePathPattern("%/inu/642/subview.do")
                .build();
        when(targetRepository.findByTargetKey("campus_map_welfare_642")).thenReturn(Optional.of(target));
        when(proposalRepository.existsByDedupKey("create-new-key")).thenReturn(false);

        DataProposal sameNameCreate = DataProposal.builder()
                .jobId("campus_map_welfare_642__old")
                .dedupKey("create-old-1")
                .domain("CAMPUS_MAP")
                .actionType(DataProposalAction.CREATE)
                .proposedValueJson("{\"name\":\"메가커피 생협\"}")
                .sourceUrl("https://www.inu.ac.kr/inu/642/subview.do")
                .contentHash("h-old")
                .evidenceQuote("메가커피 생협")
                .quoteVerified(true)
                .reason("이전 신규 제안")
                .status(DataProposalStatus.PENDING)
                .build();
        DataProposal differentNameCreate = DataProposal.builder()
                .jobId("campus_map_welfare_642__old")
                .dedupKey("create-old-2")
                .domain("CAMPUS_MAP")
                .actionType(DataProposalAction.CREATE)
                .proposedValueJson("{\"name\":\"미유카페\"}")
                .sourceUrl("https://www.inu.ac.kr/inu/642/subview.do")
                .contentHash("h-old")
                .evidenceQuote("미유카페")
                .quoteVerified(true)
                .reason("다른 매장")
                .status(DataProposalStatus.PENDING)
                .build();

        when(proposalRepository.findByDomainAndActionTypeAndStatus(
                "CAMPUS_MAP", DataProposalAction.CREATE, DataProposalStatus.PENDING
        )).thenReturn(List.of(sameNameCreate, differentNameCreate));

        String json = """
                {
                  "jobId": "campus_map_welfare_642__new",
                  "domain": "CAMPUS_MAP",
                  "status": "COMPLETED",
                  "latestContentHash": "hash-v4",
                  "proposals": [
                    {
                      "action": "CREATE",
                      "dedupKey": "create-new-key",
                      "proposedValue": {"category": "CAFE", "name": "메가커피생협", "locationLabel": "11호관 113호"},
                      "evidence": {"sourceUrl": "https://www.inu.ac.kr/inu/642/subview.do", "contentHash": "h-new", "quote": "메가커피생협", "quoteVerified": true},
                      "reason": "갱신 신규 제안",
                      "confidence": "HIGH"
                    }
                  ]
                }
                """;
        VerifyCallbackRequestDto dto = objectMapper.readValue(json, VerifyCallbackRequestDto.class);
        DataVerificationService service = new DataVerificationService(
                targetRepository, proposalRepository, agentVerifyClient, objectMapper, List.of()
        );
        Map<String, Object> result = service.handleCallback(dto);

        assertEquals(1, result.get("saved"));
        assertEquals(1, result.get("superseded"));
        assertEquals(DataProposalStatus.SUPERSEDED, sameNameCreate.getStatus());
        assertEquals(DataProposalStatus.PENDING, differentNameCreate.getStatus());
    }
}
