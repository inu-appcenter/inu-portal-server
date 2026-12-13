package kr.inuappcenterportal.inuportal.domain.campusmap.repository;

import kr.inuappcenterportal.inuportal.domain.campusmap.enums.CampusPlaceReportStatus;
import kr.inuappcenterportal.inuportal.domain.campusmap.model.CampusPlaceReport;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface CampusPlaceReportRepository extends JpaRepository<CampusPlaceReport, Long> {
    List<CampusPlaceReport> findAllByOrderByIdDesc();

    List<CampusPlaceReport> findAllByStatusOrderByIdDesc(CampusPlaceReportStatus status);
}
