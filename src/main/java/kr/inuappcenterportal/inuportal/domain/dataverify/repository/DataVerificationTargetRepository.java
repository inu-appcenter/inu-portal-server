package kr.inuappcenterportal.inuportal.domain.dataverify.repository;

import kr.inuappcenterportal.inuportal.domain.dataverify.model.DataVerificationTarget;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface DataVerificationTargetRepository extends JpaRepository<DataVerificationTarget, Long> {
    Optional<DataVerificationTarget> findByTargetKey(String targetKey);

    List<DataVerificationTarget> findAllByEnabledTrueOrderByIdAsc();

    List<DataVerificationTarget> findAllByDomainAndEnabledTrueOrderByIdAsc(String domain);
}
