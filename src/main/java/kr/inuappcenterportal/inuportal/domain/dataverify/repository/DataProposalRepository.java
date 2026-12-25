package kr.inuappcenterportal.inuportal.domain.dataverify.repository;

import jakarta.persistence.LockModeType;
import kr.inuappcenterportal.inuportal.domain.dataverify.enums.DataProposalStatus;
import kr.inuappcenterportal.inuportal.domain.dataverify.model.DataProposal;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface DataProposalRepository extends JpaRepository<DataProposal, Long> {
    boolean existsByDedupKey(String dedupKey);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from DataProposal p where p.id = :id")
    Optional<DataProposal> findByIdForUpdate(@Param("id") Long id);

    Page<DataProposal> findByDomainAndStatusOrderByIdDesc(String domain, DataProposalStatus status, Pageable pageable);

    Page<DataProposal> findByStatusOrderByIdDesc(DataProposalStatus status, Pageable pageable);

    Page<DataProposal> findByDomainOrderByIdDesc(String domain, Pageable pageable);

    Page<DataProposal> findAllByOrderByIdDesc(Pageable pageable);
}
