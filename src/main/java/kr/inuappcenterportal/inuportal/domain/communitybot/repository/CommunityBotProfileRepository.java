package kr.inuappcenterportal.inuportal.domain.communitybot.repository;

import kr.inuappcenterportal.inuportal.domain.communitybot.model.CommunityBotProfile;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface CommunityBotProfileRepository extends JpaRepository<CommunityBotProfile, Long> {

    boolean existsByCode(String code);

    @Query("SELECT b FROM CommunityBotProfile b JOIN FETCH b.member WHERE b.code = :code")
    Optional<CommunityBotProfile> findByCodeWithMember(String code);

    @Query("SELECT b FROM CommunityBotProfile b JOIN FETCH b.member WHERE b.id = :id")
    Optional<CommunityBotProfile> findByIdWithMember(Long id);

    @Query("SELECT b FROM CommunityBotProfile b JOIN FETCH b.member ORDER BY b.id ASC")
    List<CommunityBotProfile> findAllWithMemberOrderByIdAsc();

    @Query("SELECT b FROM CommunityBotProfile b JOIN FETCH b.member WHERE b.enabled = true ORDER BY b.id ASC")
    List<CommunityBotProfile> findAllEnabledWithMember();
}
