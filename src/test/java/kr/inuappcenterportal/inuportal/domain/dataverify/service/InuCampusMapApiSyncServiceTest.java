package kr.inuappcenterportal.inuportal.domain.dataverify.service;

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
import kr.inuappcenterportal.inuportal.domain.dataverify.client.InuCampusMapApiClient;
import kr.inuappcenterportal.inuportal.domain.dataverify.client.InuCampusMapApiClient.OfficialPlaceDetail;
import kr.inuappcenterportal.inuportal.domain.dataverify.client.InuCampusMapApiClient.OfficialPlaceSummary;
import kr.inuappcenterportal.inuportal.domain.dataverify.dto.OfficialCampusMapSyncResultDto;
import kr.inuappcenterportal.inuportal.domain.dataverify.model.DataProposal;
import kr.inuappcenterportal.inuportal.domain.dataverify.repository.DataProposalRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class InuCampusMapApiSyncServiceTest {

    @Mock
    private InuCampusMapApiClient apiClient;
    @Mock
    private CampusPlaceRepository placeRepository;
    @Mock
    private CampusPlaceService campusPlaceService;
    @Mock
    private DataProposalRepository proposalRepository;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private InuCampusMapApiSyncService syncService;

    @BeforeEach
    void setUp() {
        syncService = new InuCampusMapApiSyncService(
                apiClient,
                placeRepository,
                campusPlaceService,
                proposalRepository,
                objectMapper
        );
    }

    @Test
    void syncOfficialCampusMap_updatesMatchedBuildingAndPreservesDepartmentsAndNote() throws Exception {
        Map<String, Object> attrs = new LinkedHashMap<>();
        attrs.put(CampusPlaceAttributeKeys.DEPARTMENTS, List.of(Map.of("name", "컴퓨터공학부")));
        CampusPlace existing = CampusPlace.builder()
                .category(CampusPlaceCategory.BUILDING)
                .campus(CampusType.SONGDO)
                .subCategory("송도캠퍼스")
                .name("정보기술대학")
                .locationLabel("7호관")
                .latitude(37.374000)
                .longitude(126.633000)
                .attributes(attrs)
                .note("학생회실 안내")
                .imageUrls(List.of("https://www.inu.ac.kr/old.jpg"))
                .currentVersion(3)
                .status(CampusPlaceStatus.ACTIVE)
                .build();
        ReflectionTestUtils.setField(existing, "id", 10L);

        when(placeRepository.findAllByStatusOrderByIdAsc(CampusPlaceStatus.ACTIVE)).thenReturn(List.of(existing));
        when(apiClient.fetchPlaceList("8")).thenReturn(List.of(summary("107", "8", "07.정보기술대학", "37.374500", "126.633500")));
        when(apiClient.fetchPlaceList("10")).thenReturn(List.of());
        when(apiClient.fetchPlaceList("9")).thenReturn(List.of());
        when(apiClient.fetchPlaceDetail("107")).thenReturn(detail(
                "07.정보기술대학",
                "/sites/inu/atchmnfl/campusMap/new.jpg",
                "032-835-8490",
                "<p>IT 건물</p>",
                "<dl><dt>FL01</dt><dd><ul><li><span>101</span>행정실</li></ul></dd></dl>"
        ));

        OfficialCampusMapSyncResultDto result = syncService.syncOfficialCampusMap(null);

        assertThat(result.getUpdatedCount()).isEqualTo(1);
        assertThat(result.getCreatedCount()).isZero();
        assertThat(result.getImageProposalCount()).isZero();

        ArgumentCaptor<CampusPlaceUpdateRequest> captor = ArgumentCaptor.forClass(CampusPlaceUpdateRequest.class);
        verify(campusPlaceService).updatePlaceBySystem(eq(InuCampusMapApiSyncService.SYSTEM_NICKNAME), eq(10L), captor.capture());
        CampusPlaceUpdateRequest req = captor.getValue();
        assertThat(req.getName()).isEqualTo("정보기술대학");
        assertThat(req.getLocationLabel()).isEqualTo("7호관");
        assertThat(req.getNote()).isEqualTo("학생회실 안내");
        assertThat(req.getAttributes()).containsKey(CampusPlaceAttributeKeys.DEPARTMENTS);
        assertThat(req.getAttributes()).containsEntry(CampusPlaceAttributeKeys.PHONE, "032-835-8490");
        assertThat(req.getAttributes()).containsEntry(CampusPlaceAttributeKeys.OFFICIAL_ARTCL_SEQ, "107");
        assertThat(req.getAttributes()).containsKey(CampusPlaceAttributeKeys.FLOORS);
        assertThat(req.getImageUrls()).containsExactly("https://www.inu.ac.kr/sites/inu/atchmnfl/campusMap/new.jpg");
        assertThat(req.getEditSummary()).isEqualTo("공식 캠퍼스맵(739) 정기 자동 동기화");
    }

    @Test
    void syncOfficialCampusMap_protectsCustomImageWithProposal() throws Exception {
        Map<String, Object> attrs = new LinkedHashMap<>();
        attrs.put(CampusPlaceAttributeKeys.OFFICIAL_ARTCL_SEQ, "101");
        CampusPlace existing = CampusPlace.builder()
                .category(CampusPlaceCategory.BUILDING)
                .campus(CampusType.SONGDO)
                .subCategory("송도캠퍼스")
                .name("대학본부")
                .locationLabel("1호관")
                .latitude(37.375000)
                .longitude(126.634000)
                .attributes(attrs)
                .note("")
                .imageUrls(List.of("https://intip.inuappcenter.kr/images/custom-hq.png"))
                .currentVersion(1)
                .status(CampusPlaceStatus.ACTIVE)
                .build();
        ReflectionTestUtils.setField(existing, "id", 1L);

        when(placeRepository.findAllByStatusOrderByIdAsc(CampusPlaceStatus.ACTIVE)).thenReturn(List.of(existing));
        when(apiClient.fetchPlaceList("8")).thenReturn(List.of(summary("101", "8", "01.대학본부", "37.375000", "126.634000")));
        when(apiClient.fetchPlaceList("10")).thenReturn(List.of());
        when(apiClient.fetchPlaceList("9")).thenReturn(List.of());
        when(apiClient.fetchPlaceDetail("101")).thenReturn(detail(
                "01.대학본부",
                "/sites/inu/atchmnfl/campusMap/hq.jpg",
                null,
                null,
                null
        ));
        when(proposalRepository.existsByDedupKey(anyString())).thenReturn(false);

        OfficialCampusMapSyncResultDto result = syncService.syncOfficialCampusMap(null);

        assertThat(result.getUnchangedCount()).isEqualTo(1);
        assertThat(result.getImageProposalCount()).isEqualTo(1);
        verify(campusPlaceService, never()).updatePlaceBySystem(anyString(), any(), any());

        ArgumentCaptor<DataProposal> proposalCaptor = ArgumentCaptor.forClass(DataProposal.class);
        verify(proposalRepository).save(proposalCaptor.capture());
        assertThat(proposalCaptor.getValue().getDedupKey()).hasSize(64);
        assertThat(proposalCaptor.getValue().getProposedValueJson())
                .contains("https://www.inu.ac.kr/sites/inu/atchmnfl/campusMap/hq.jpg");
    }

    @Test
    void syncOfficialCampusMap_skipsNonBuildingAndCreatesJemulpoBuilding() throws Exception {
        when(placeRepository.findAllByStatusOrderByIdAsc(CampusPlaceStatus.ACTIVE)).thenReturn(List.of());
        when(apiClient.fetchPlaceList("8")).thenReturn(List.of());
        when(apiClient.fetchPlaceList("10")).thenReturn(List.of());
        when(apiClient.fetchPlaceList("9")).thenReturn(List.of(
                summary("201", "9", "성지관", "37.466000", "126.663000"),
                summary("202", "9", "자동심장충격기(1대)", "37.466100", "126.663100")
        ));
        when(apiClient.fetchPlaceDetail("201")).thenReturn(detail("성지관", null, "032-770-8000", null, null));

        OfficialCampusMapSyncResultDto result = syncService.syncOfficialCampusMap(null);

        assertThat(result.getFetchedCount()).isEqualTo(2);
        assertThat(result.getSkippedNonBuildingCount()).isEqualTo(1);
        assertThat(result.getCreatedCount()).isEqualTo(1);

        ArgumentCaptor<CampusPlaceCreateRequest> captor = ArgumentCaptor.forClass(CampusPlaceCreateRequest.class);
        verify(campusPlaceService).createPlaceBySystem(eq(InuCampusMapApiSyncService.SYSTEM_NICKNAME), captor.capture());
        CampusPlaceCreateRequest req = captor.getValue();
        assertThat(req.getCampus()).isEqualTo(CampusType.JEMULPO);
        assertThat(req.getLocationLabel()).isEqualTo("제물포캠퍼스");
        assertThat(req.getName()).isEqualTo("성지관");
    }

    @Test
    void findMatchingBuilding_matchesByNormalizedLocationLabel() {
        CampusPlace annexA = CampusPlace.builder()
                .category(CampusPlaceCategory.BUILDING)
                .campus(CampusType.MICHUHOL)
                .name("사범대학")
                .locationLabel("미추홀별관A동")
                .latitude(37.37)
                .longitude(126.63)
                .build();
        ReflectionTestUtils.setField(annexA, "id", 32L);

        CampusPlace matched = syncService.findMatchingBuilding(
                List.of(annexA), CampusType.MICHUHOL, "999", "미추홀 별관 A동"
        );

        assertThat(matched).isNotNull();
        assertThat(matched.getId()).isEqualTo(32L);
    }

    @Test
    void syncOfficialCampusMap_attachesAedLocationsToExistingBuilding() throws Exception {
        Map<String, Object> attrs = new LinkedHashMap<>();
        attrs.put(CampusPlaceAttributeKeys.DEPARTMENTS, List.of(Map.of("name", "행정학과")));
        attrs.put(CampusPlaceAttributeKeys.OFFICIAL_ARTCL_SEQ, "1");
        CampusPlace hq = CampusPlace.builder()
                .category(CampusPlaceCategory.BUILDING)
                .campus(CampusType.SONGDO)
                .subCategory("송도캠퍼스")
                .name("대학본부")
                .locationLabel("1호관")
                .latitude(37.375)
                .longitude(126.634)
                .attributes(attrs)
                .note("본관 메모")
                .imageUrls(List.of("https://www.inu.ac.kr/hq.jpg"))
                .currentVersion(1)
                .status(CampusPlaceStatus.ACTIVE)
                .build();
        ReflectionTestUtils.setField(hq, "id", 1L);

        when(placeRepository.findAllByStatusOrderByIdAsc(CampusPlaceStatus.ACTIVE)).thenReturn(List.of(hq));
        when(apiClient.fetchPlaceList("8")).thenReturn(List.of(
                summary("1", "8", "01.대학본부", "37.375", "126.634"),
                summary("90", "8", "자동심장충격기(31대)", "37.376", "126.635")
        ));
        when(apiClient.fetchPlaceList("10")).thenReturn(List.of());
        when(apiClient.fetchPlaceList("9")).thenReturn(List.of());
        when(apiClient.fetchPlaceDetail("1")).thenReturn(detail("01.대학본부", "/hq.jpg", null, null, null));
        when(apiClient.fetchPlaceDetail("90")).thenReturn(detail(
                "자동심장충격기(31대)", null, null, null,
                "<dl><dt>1호관 대학본부</dt><dd><ul><li><span></span>지하 1층</li><li><span></span>5층</li></ul></dd></dl>"
        ));

        OfficialCampusMapSyncResultDto result = syncService.syncOfficialCampusMap(null);

        assertThat(result.getSkippedNonBuildingCount()).isEqualTo(1);
        assertThat(result.getCreatedCount()).isZero();

        ArgumentCaptor<CampusPlaceUpdateRequest> captor = ArgumentCaptor.forClass(CampusPlaceUpdateRequest.class);
        verify(campusPlaceService).updatePlaceBySystem(eq(InuCampusMapApiSyncService.SYSTEM_NICKNAME), eq(1L), captor.capture());
        assertThat(captor.getValue().getNote()).isEqualTo("본관 메모");
        assertThat(captor.getValue().getAttributes()).containsKey(CampusPlaceAttributeKeys.DEPARTMENTS);
        assertThat(captor.getValue().getAttributes()).containsEntry(
                CampusPlaceAttributeKeys.AED_LOCATIONS, List.of("지하 1층", "5층")
        );
    }

    private OfficialPlaceSummary summary(String seq, String ctgrSeq, String name, String lat, String lng) throws Exception {
        Map<String, Object> map = Map.of(
                "artclSeq", seq,
                "ctgrSeq", ctgrSeq,
                "artclNm", name,
                "latitude", lat,
                "longitude", lng
        );
        return objectMapper.convertValue(map, OfficialPlaceSummary.class);
    }

    private OfficialPlaceDetail detail(String name, String imgPath, String telno, String desc, String facility) throws Exception {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("artclNm", name);
        map.put("imgPath", imgPath);
        map.put("telno", telno);
        map.put("artclCn", desc);
        map.put("facilityCn", facility);
        return objectMapper.convertValue(map, OfficialPlaceDetail.class);
    }
}
