package kr.inuappcenterportal.inuportal.domain.campusmap.repository;

import kr.inuappcenterportal.inuportal.domain.campusmap.enums.CampusPlaceStatus;
import kr.inuappcenterportal.inuportal.domain.campusmap.model.CampusPlace;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface CampusPlaceRepository extends JpaRepository<CampusPlace, Long> {
    List<CampusPlace> findAllByStatusOrderByIdAsc(CampusPlaceStatus status);

    List<CampusPlace> findAllByOrderByIdAsc();

    Optional<CampusPlace> findByLegacyKey(String legacyKey);
}
