package kr.inuappcenterportal.inuportal.domain.dataverify.repository;

import jakarta.persistence.LockModeType;
import kr.inuappcenterportal.inuportal.domain.dataverify.enums.DataProposalAction;
import kr.inuappcenterportal.inuportal.domain.dataverify.enums.DataProposalConfidence;
import kr.inuappcenterportal.inuportal.domain.dataverify.enums.DataProposalStatus;
import kr.inuappcenterportal.inuportal.domain.dataverify.model.DataProposal;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface DataProposalRepository extends JpaRepository<DataProposal, Long> {
    boolean existsByDedupKey(String dedupKey);

    List<DataProposal> findByDomainAndTargetEntityIdAndStatus(
            String domain,
            Long targetEntityId,
            DataProposalStatus status
    );

    List<DataProposal> findByDomainAndActionTypeAndStatus(
            String domain,
            DataProposalAction actionType,
            DataProposalStatus status
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from DataProposal p where p.id = :id")
    Optional<DataProposal> findByIdForUpdate(@Param("id") Long id);

    @Query("""
            select p from DataProposal p
            where (:domain is null or p.domain = :domain)
              and (:status is null or p.status = :status)
              and (:quoteVerified is null or p.quoteVerified = :quoteVerified)
              and (:deepVerified is null or coalesce(p.deepVerified, false) = :deepVerified)
              and (:confidence is null or p.confidence = :confidence)
            order by p.id desc
            """)
    Page<DataProposal> searchProposals(
            @Param("domain") String domain,
            @Param("status") DataProposalStatus status,
            @Param("quoteVerified") Boolean quoteVerified,
            @Param("deepVerified") Boolean deepVerified,
            @Param("confidence") DataProposalConfidence confidence,
            Pageable pageable
    );

    Page<DataProposal> findByDomainAndStatusOrderByIdDesc(String domain, DataProposalStatus status, Pageable pageable);

    Page<DataProposal> findByStatusOrderByIdDesc(DataProposalStatus status, Pageable pageable);

    Page<DataProposal> findByDomainOrderByIdDesc(String domain, Pageable pageable);

    Page<DataProposal> findAllByOrderByIdDesc(Pageable pageable);
}
