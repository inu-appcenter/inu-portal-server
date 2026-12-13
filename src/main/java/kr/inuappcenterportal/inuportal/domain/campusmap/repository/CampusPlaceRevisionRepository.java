package kr.inuappcenterportal.inuportal.domain.campusmap.repository;

import kr.inuappcenterportal.inuportal.domain.campusmap.model.CampusPlaceRevision;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface CampusPlaceRevisionRepository extends JpaRepository<CampusPlaceRevision, Long> {
    List<CampusPlaceRevision> findByPlaceIdOrderByVersionDesc(Long placeId, Pageable pageable);

    List<CampusPlaceRevision> findAllByOrderByIdDesc(Pageable pageable);

    Optional<CampusPlaceRevision> findByPlaceIdAndVersion(Long placeId, Integer version);
}
