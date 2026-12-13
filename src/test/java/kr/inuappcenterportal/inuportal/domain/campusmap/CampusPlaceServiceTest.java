package kr.inuappcenterportal.inuportal.domain.campusmap;

import kr.inuappcenterportal.inuportal.domain.campusmap.dto.req.CampusPlaceArchiveRequest;
import kr.inuappcenterportal.inuportal.domain.campusmap.dto.req.CampusPlaceCreateRequest;
import kr.inuappcenterportal.inuportal.domain.campusmap.dto.req.CampusPlaceRollbackRequest;
import kr.inuappcenterportal.inuportal.domain.campusmap.dto.req.CampusPlaceSeedItem;
import kr.inuappcenterportal.inuportal.domain.campusmap.dto.req.CampusPlaceUpdateRequest;
import kr.inuappcenterportal.inuportal.domain.campusmap.dto.res.CampusPlaceAdminReportResponse;
import kr.inuappcenterportal.inuportal.domain.campusmap.dto.res.CampusPlaceResponse;
import kr.inuappcenterportal.inuportal.domain.campusmap.enums.CampusPlaceCategory;
import kr.inuappcenterportal.inuportal.domain.campusmap.enums.CampusPlaceReportStatus;
import kr.inuappcenterportal.inuportal.domain.campusmap.enums.CampusPlaceStatus;
import kr.inuappcenterportal.inuportal.domain.campusmap.enums.CampusType;
import kr.inuappcenterportal.inuportal.domain.campusmap.enums.RevisionActionType;
import kr.inuappcenterportal.inuportal.domain.campusmap.model.CampusPlace;
import kr.inuappcenterportal.inuportal.domain.campusmap.model.CampusPlaceReport;
import kr.inuappcenterportal.inuportal.domain.campusmap.model.CampusPlaceRevision;
import kr.inuappcenterportal.inuportal.domain.campusmap.repository.CampusPlaceReportRepository;
import kr.inuappcenterportal.inuportal.domain.campusmap.repository.CampusPlaceRepository;
import kr.inuappcenterportal.inuportal.domain.campusmap.repository.CampusPlaceRevisionRepository;
import kr.inuappcenterportal.inuportal.domain.campusmap.service.CampusPlaceDepartmentResolver;
import kr.inuappcenterportal.inuportal.domain.campusmap.service.CampusPlaceDiffCalculator;
import kr.inuappcenterportal.inuportal.domain.campusmap.service.CampusPlaceService;
import kr.inuappcenterportal.inuportal.domain.department.model.SchoolDepartment;
import kr.inuappcenterportal.inuportal.domain.department.repository.SchoolDepartmentRepository;
import kr.inuappcenterportal.inuportal.domain.image.service.ImageService;
import kr.inuappcenterportal.inuportal.domain.member.model.Member;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyErrorCode;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CampusPlaceServiceTest {

    @Mock
    private CampusPlaceRepository placeRepository;

    @Mock
    private CampusPlaceRevisionRepository revisionRepository;

    @Mock
    private CampusPlaceReportRepository reportRepository;

    @Mock
    private SchoolDepartmentRepository schoolDepartmentRepository;

    @Mock
    private ImageService imageService;

    private CampusPlaceDiffCalculator diffCalculator;
    private CampusPlaceDepartmentResolver departmentResolver;
    private CampusPlaceService service;
    private Member editor;

    @BeforeEach
    void setUp() {
        diffCalculator = new CampusPlaceDiffCalculator();
        departmentResolver = new CampusPlaceDepartmentResolver(schoolDepartmentRepository);
        service = new CampusPlaceService(
                placeRepository,
                revisionRepository,
                reportRepository,
                diffCalculator,
                departmentResolver,
                imageService
        );
        lenient().when(schoolDepartmentRepository.findAllByActiveTrueOrderByNameAscCodeAsc())
                .thenReturn(List.of());
        editor = mock(Member.class);
        lenient().when(editor.getId()).thenReturn(42L);
        lenient().when(editor.getNickname()).thenReturn("횃불이");
    }

    @Test
    void createPlaceInitializesVersionOneAndCreateRevision() {
        CampusPlaceCreateRequest req = new CampusPlaceCreateRequest();
        ReflectionTestUtils.setField(req, "category", CampusPlaceCategory.RESTROOM);
        ReflectionTestUtils.setField(req, "campus", CampusType.SONGDO);
        ReflectionTestUtils.setField(req, "subCategory", "남녀공용 휴게실");
        ReflectionTestUtils.setField(req, "name", "7호관 2층 라운지");
        ReflectionTestUtils.setField(req, "locationLabel", "7호관 2층");
        ReflectionTestUtils.setField(req, "roomNumber", "7-201");
        ReflectionTestUtils.setField(req, "latitude", 37.3741);
        ReflectionTestUtils.setField(req, "longitude", 126.6342);
        ReflectionTestUtils.setField(req, "attributes", Map.of("bedCount", "4"));
        ReflectionTestUtils.setField(req, "note", "콘센트 다수");
        ReflectionTestUtils.setField(req, "imageUrls", List.of());
        ReflectionTestUtils.setField(req, "editSummary", "신규 휴게실 등록");

        when(placeRepository.save(any(CampusPlace.class))).thenAnswer(inv -> {
            CampusPlace entity = inv.getArgument(0);
            ReflectionTestUtils.setField(entity, "id", 10L);
            return entity;
        });

        CampusPlaceResponse res = service.createPlace(editor, req);

        assertThat(res.getId()).isEqualTo(10L);
        assertThat(res.getCurrentVersion()).isEqualTo(1);
        assertThat(res.getLastEditorNickname()).isEqualTo("횃불이");

        ArgumentCaptor<CampusPlaceRevision> revCaptor = ArgumentCaptor.forClass(CampusPlaceRevision.class);
        verify(revisionRepository).save(revCaptor.capture());
        assertThat(revCaptor.getValue().getActionType()).isEqualTo(RevisionActionType.CREATE);
        assertThat(revCaptor.getValue().getVersion()).isEqualTo(1);
        assertThat(revCaptor.getValue().getAuthorNickname()).isEqualTo("횃불이");
    }

    @Test
    void updatePlaceIncrementsVersionAndStoresDiff() {
        CampusPlace existing = samplePlace(10L, 1, "기존 이름", "기존 메모");
        when(placeRepository.findById(10L)).thenReturn(Optional.of(existing));

        CampusPlaceUpdateRequest req = new CampusPlaceUpdateRequest();
        ReflectionTestUtils.setField(req, "baseVersion", 1);
        ReflectionTestUtils.setField(req, "category", CampusPlaceCategory.RESTROOM);
        ReflectionTestUtils.setField(req, "campus", CampusType.SONGDO);
        ReflectionTestUtils.setField(req, "name", "수정된 이름");
        ReflectionTestUtils.setField(req, "locationLabel", "7호관 2층");
        ReflectionTestUtils.setField(req, "latitude", 37.3741);
        ReflectionTestUtils.setField(req, "longitude", 126.6342);
        ReflectionTestUtils.setField(req, "note", "변경된 메모");
        ReflectionTestUtils.setField(req, "editSummary", "이름 및 메모 수정");

        CampusPlaceResponse res = service.updatePlace(editor, 10L, req);

        assertThat(res.getCurrentVersion()).isEqualTo(2);
        assertThat(res.getName()).isEqualTo("수정된 이름");

        ArgumentCaptor<CampusPlaceRevision> revCaptor = ArgumentCaptor.forClass(CampusPlaceRevision.class);
        verify(revisionRepository).save(revCaptor.capture());
        assertThat(revCaptor.getValue().getActionType()).isEqualTo(RevisionActionType.UPDATE);
        assertThat(revCaptor.getValue().getVersion()).isEqualTo(2);
        assertThat(revCaptor.getValue().getDiff())
                .extracting(item -> item.get("field"))
                .containsExactlyInAnyOrder("name", "note");
    }

    @Test
    void updatePlaceThrowsConflictWhenBaseVersionMismatches() {
        CampusPlace existing = samplePlace(10L, 3, "현재 이름", "메모");
        when(placeRepository.findById(10L)).thenReturn(Optional.of(existing));

        CampusPlaceUpdateRequest req = new CampusPlaceUpdateRequest();
        ReflectionTestUtils.setField(req, "baseVersion", 2);
        ReflectionTestUtils.setField(req, "category", CampusPlaceCategory.RESTROOM);
        ReflectionTestUtils.setField(req, "name", "충돌 수정");
        ReflectionTestUtils.setField(req, "locationLabel", "7호관");
        ReflectionTestUtils.setField(req, "latitude", 37.374);
        ReflectionTestUtils.setField(req, "longitude", 126.634);
        ReflectionTestUtils.setField(req, "editSummary", "충돌 테스트");

        assertThatThrownBy(() -> service.updatePlace(editor, 10L, req))
                .isInstanceOf(MyException.class)
                .satisfies(ex -> assertThat(((MyException) ex).getErrorCode())
                        .isEqualTo(MyErrorCode.CAMPUS_PLACE_VERSION_CONFLICT));
    }

    @Test
    void rollbackPlaceAppendsNewVersionWithTargetSnapshot() {
        CampusPlace current = samplePlace(10L, 2, "훼손된 이름", "잘못된 메모");
        CampusPlace v1Entity = samplePlace(10L, 1, "원본 이름", "원본 메모");
        CampusPlaceRevision v1Revision = CampusPlaceRevision.builder()
                .placeId(10L)
                .version(1)
                .actionType(RevisionActionType.CREATE)
                .snapshot(diffCalculator.toSnapshot(v1Entity))
                .diff(List.of())
                .editSummary("초기 등록")
                .authorId(1L)
                .authorNickname("작성자")
                .build();

        when(placeRepository.findById(10L)).thenReturn(Optional.of(current));
        when(revisionRepository.findByPlaceIdAndVersion(10L, 1)).thenReturn(Optional.of(v1Revision));

        CampusPlaceRollbackRequest req = new CampusPlaceRollbackRequest();
        ReflectionTestUtils.setField(req, "baseVersion", 2);
        ReflectionTestUtils.setField(req, "targetVersion", 1);

        CampusPlaceResponse res = service.rollbackPlace(editor, 10L, req);

        assertThat(res.getCurrentVersion()).isEqualTo(3);
        assertThat(res.getName()).isEqualTo("원본 이름");
        assertThat(res.getNote()).isEqualTo("원본 메모");

        ArgumentCaptor<CampusPlaceRevision> revCaptor = ArgumentCaptor.forClass(CampusPlaceRevision.class);
        verify(revisionRepository).save(revCaptor.capture());
        assertThat(revCaptor.getValue().getActionType()).isEqualTo(RevisionActionType.ROLLBACK);
        assertThat(revCaptor.getValue().getRolledBackFromVersion()).isEqualTo(1);
        assertThat(revCaptor.getValue().getVersion()).isEqualTo(3);
    }

    @Test
    void rollbackToCurrentVersionThrowsInvalidRollback() {
        CampusPlace current = samplePlace(10L, 2, "이름", "메모");
        when(placeRepository.findById(10L)).thenReturn(Optional.of(current));

        CampusPlaceRollbackRequest req = new CampusPlaceRollbackRequest();
        ReflectionTestUtils.setField(req, "baseVersion", 2);
        ReflectionTestUtils.setField(req, "targetVersion", 2);

        assertThatThrownBy(() -> service.rollbackPlace(editor, 10L, req))
                .isInstanceOf(MyException.class)
                .satisfies(ex -> assertThat(((MyException) ex).getErrorCode())
                        .isEqualTo(MyErrorCode.CAMPUS_PLACE_INVALID_ROLLBACK));
    }

    @Test
    void archivePlaceChangesStatusToArchived() {
        CampusPlace current = samplePlace(10L, 1, "폐쇄된 장소", "메모");
        when(placeRepository.findById(10L)).thenReturn(Optional.of(current));

        CampusPlaceArchiveRequest req = new CampusPlaceArchiveRequest();
        ReflectionTestUtils.setField(req, "baseVersion", 1);
        ReflectionTestUtils.setField(req, "editSummary", "운영 종료");

        CampusPlaceResponse res = service.archivePlace(editor, 10L, req);

        assertThat(res.getStatus()).isEqualTo(CampusPlaceStatus.ARCHIVED);
        assertThat(res.getCurrentVersion()).isEqualTo(2);

        ArgumentCaptor<CampusPlaceRevision> revCaptor = ArgumentCaptor.forClass(CampusPlaceRevision.class);
        verify(revisionRepository).save(revCaptor.capture());
        assertThat(revCaptor.getValue().getActionType()).isEqualTo(RevisionActionType.ARCHIVE);
    }

    @Test
    void seedPlacesIsIdempotentByLegacyKey() {
        CampusPlaceSeedItem existingItem = new CampusPlaceSeedItem();
        ReflectionTestUtils.setField(existingItem, "legacyKey", "school:7");
        ReflectionTestUtils.setField(existingItem, "category", CampusPlaceCategory.BUILDING);
        ReflectionTestUtils.setField(existingItem, "name", "7호관");
        ReflectionTestUtils.setField(existingItem, "locationLabel", "7호관");
        ReflectionTestUtils.setField(existingItem, "latitude", 37.374);
        ReflectionTestUtils.setField(existingItem, "longitude", 126.634);

        CampusPlaceSeedItem newItem = new CampusPlaceSeedItem();
        ReflectionTestUtils.setField(newItem, "legacyKey", "cafe:11");
        ReflectionTestUtils.setField(newItem, "category", CampusPlaceCategory.CAFE);
        ReflectionTestUtils.setField(newItem, "name", "복지회관 카페");
        ReflectionTestUtils.setField(newItem, "locationLabel", "11호관");
        ReflectionTestUtils.setField(newItem, "latitude", 37.375);
        ReflectionTestUtils.setField(newItem, "longitude", 126.633);

        when(placeRepository.findByLegacyKey("school:7")).thenReturn(Optional.of(samplePlace(1L, 1, "7호관", "")));
        when(placeRepository.findByLegacyKey("cafe:11")).thenReturn(Optional.empty());
        when(placeRepository.save(any(CampusPlace.class))).thenAnswer(inv -> {
            CampusPlace entity = inv.getArgument(0);
            ReflectionTestUtils.setField(entity, "id", 2L);
            return entity;
        });

        Map<String, Integer> result = service.seedPlaces(editor, List.of(existingItem, newItem));

        assertThat(result.get("createdCount")).isEqualTo(1);
        assertThat(result.get("skippedCount")).isEqualTo(1);
    }

    @Test
    void createPlaceStripsExampleComAndResolvesOfficialDepartmentHomepage() {
        SchoolDepartment cse = SchoolDepartment.create("0000077", "컴퓨터공학부", 2026, "1");
        when(schoolDepartmentRepository.findAllByActiveTrueOrderByNameAscCodeAsc())
                .thenReturn(List.of(cse));

        CampusPlaceCreateRequest req = new CampusPlaceCreateRequest();
        ReflectionTestUtils.setField(req, "category", CampusPlaceCategory.BUILDING);
        ReflectionTestUtils.setField(req, "campus", CampusType.SONGDO);
        ReflectionTestUtils.setField(req, "name", "정보기술대학");
        ReflectionTestUtils.setField(req, "locationLabel", "7호관");
        ReflectionTestUtils.setField(req, "latitude", 37.374);
        ReflectionTestUtils.setField(req, "longitude", 126.634);
        ReflectionTestUtils.setField(req, "attributes", Map.of(
                "departments", List.of(Map.of("name", "컴퓨터공학부", "link", "https://www.example.com/컴퓨터공학부"))
        ));
        ReflectionTestUtils.setField(req, "editSummary", "학과 정보 연결");

        when(placeRepository.save(any(CampusPlace.class))).thenAnswer(inv -> {
            CampusPlace entity = inv.getArgument(0);
            ReflectionTestUtils.setField(entity, "id", 7L);
            return entity;
        });

        CampusPlaceResponse res = service.createPlace(editor, req);

        assertThat(res.getDepartments()).hasSize(1);
        assertThat(res.getDepartments().get(0).getCode()).isEqualTo("0000077");
        assertThat(res.getDepartments().get(0).getName()).isEqualTo("컴퓨터공학부");
        assertThat(res.getDepartments().get(0).getHomepageUrl()).isEqualTo("https://cse.inu.ac.kr");
        assertThat(res.getAttributes().get("departmentCodes")).isEqualTo(List.of("0000077"));
    }

    @Test
    void getActivePlacesReflectsRenamedSchoolDepartmentByCode() {
        SchoolDepartment renamed = SchoolDepartment.create("0000913", "Global Trade & Service학부", 2026, "1");
        when(schoolDepartmentRepository.findAllByActiveTrueOrderByNameAscCodeAsc())
                .thenReturn(List.of(renamed));

        CampusPlace building = CampusPlace.builder()
                .category(CampusPlaceCategory.BUILDING)
                .campus(CampusType.SONGDO)
                .name("사회과학·법학·글로벌정경대학")
                .locationLabel("13호관")
                .latitude(37.374)
                .longitude(126.634)
                .attributes(Map.of("departmentCodes", List.of("0000913")))
                .note("")
                .imageUrls(List.of())
                .currentVersion(1)
                .status(CampusPlaceStatus.ACTIVE)
                .build();
        ReflectionTestUtils.setField(building, "id", 13L);
        when(placeRepository.findAllByStatusOrderByIdAsc(CampusPlaceStatus.ACTIVE))
                .thenReturn(List.of(building));

        List<CampusPlaceResponse> places = service.getActivePlaces();

        assertThat(places).hasSize(1);
        assertThat(places.get(0).getDepartments()).hasSize(1);
        assertThat(places.get(0).getDepartments().get(0).getName()).isEqualTo("Global Trade & Service학부");
        assertThat(places.get(0).getDepartments().get(0).getHomepageUrl()).isEqualTo("https://trade.inu.ac.kr");
    }

    @Test
    void restorePlaceReactivatesArchivedPlaceAndSavesRestoreRevision() {
        CampusPlace archived = samplePlace(10L, 2, "숨겨진 장소", "메모");
        archived.archive(1L, "관리자");
        when(placeRepository.findById(10L)).thenReturn(Optional.of(archived));

        CampusPlaceResponse res = service.restorePlace(editor, 10L);

        assertThat(res.getStatus()).isEqualTo(CampusPlaceStatus.ACTIVE);
        assertThat(res.getCurrentVersion()).isEqualTo(4);

        ArgumentCaptor<CampusPlaceRevision> revCaptor = ArgumentCaptor.forClass(CampusPlaceRevision.class);
        verify(revisionRepository).save(revCaptor.capture());
        assertThat(revCaptor.getValue().getActionType()).isEqualTo(RevisionActionType.RESTORE);
    }

    @Test
    void handleReportUpdatesStatusAndReturnsPlaceInfo() {
        CampusPlaceReport report = CampusPlaceReport.builder()
                .placeId(10L)
                .revisionVersion(2)
                .reason("허위 정보")
                .reporterId(5L)
                .reporterNickname("신고자")
                .build();
        ReflectionTestUtils.setField(report, "id", 77L);

        when(reportRepository.findById(77L)).thenReturn(Optional.of(report));
        when(placeRepository.findById(10L)).thenReturn(Optional.of(samplePlace(10L, 2, "학생회관", "")));

        CampusPlaceAdminReportResponse res = service.handleReport(editor, 77L, CampusPlaceReportStatus.RESOLVED);

        assertThat(res.getStatus()).isEqualTo(CampusPlaceReportStatus.RESOLVED);
        assertThat(res.getHandledByNickname()).isEqualTo("횃불이");
        assertThat(res.getPlaceName()).isEqualTo("학생회관");
    }

    @Test
    void getAdminReportsFiltersByStatus() {
        CampusPlaceReport pendingReport = CampusPlaceReport.builder()
                .placeId(10L)
                .revisionVersion(1)
                .reason("위치 오류")
                .reporterId(5L)
                .reporterNickname("신고자")
                .build();
        ReflectionTestUtils.setField(pendingReport, "id", 1L);

        when(reportRepository.findAllByStatusOrderByIdDesc(CampusPlaceReportStatus.PENDING))
                .thenReturn(List.of(pendingReport));
        when(placeRepository.findAllById(List.of(10L)))
                .thenReturn(List.of(samplePlace(10L, 1, "복지회관", "")));

        List<CampusPlaceAdminReportResponse> result = service.getAdminReports("PENDING");

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getPlaceName()).isEqualTo("복지회관");
        assertThat(result.get(0).getStatus()).isEqualTo(CampusPlaceReportStatus.PENDING);
    }

    private CampusPlace samplePlace(Long id, int version, String name, String note) {
        CampusPlace place = CampusPlace.builder()
                .category(CampusPlaceCategory.RESTROOM)
                .campus(CampusType.SONGDO)
                .name(name)
                .locationLabel("7호관 2층")
                .latitude(37.3741)
                .longitude(126.6342)
                .attributes(Map.of())
                .note(note)
                .imageUrls(List.of())
                .currentVersion(version)
                .status(CampusPlaceStatus.ACTIVE)
                .lastEditorId(1L)
                .lastEditorNickname("초기작성자")
                .build();
        ReflectionTestUtils.setField(place, "id", id);
        return place;
    }
}
