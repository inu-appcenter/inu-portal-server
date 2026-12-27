package kr.inuappcenterportal.inuportal.domain.post.repository;

import jakarta.persistence.LockModeType;
import kr.inuappcenterportal.inuportal.domain.member.model.Member;
import kr.inuappcenterportal.inuportal.domain.post.model.Post;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface PostRepository extends JpaRepository<Post,Long> {

    Optional<Post> findByIdAndIsDeletedFalse(Long id);

    @Query("SELECT p FROM Post p WHERE p.isDeleted = false")
    List<Post> findAllByIsDeletedFalse();

    @Query("SELECT p FROM Post p LEFT JOIN FETCH p.member m WHERE p.id = :id AND p.isDeleted = false")
    Optional<Post> findByIdAndIsDeletedFalseWithPostMember(Long id);

    List<Post> findByCategoryAndIdLessThanAndIsDeletedFalse(String category,Long id,Pageable pageable);
    long count();
    List<Post> findAllByMemberAndIsDeletedFalse(Member member, Sort sort);

    @Query(value = "SELECT * FROM post WHERE is_deleted = false AND MATCH(title, content) AGAINST(?1 IN NATURAL LANGUAGE MODE)", nativeQuery = true)
    Page<Post> searchByKeyword(String keyword,Pageable pageable);
    @Query(value = "SELECT * FROM post WHERE is_deleted = false AND MATCH(title, content) AGAINST(?1 IN BOOLEAN MODE) ORDER BY good DESC", nativeQuery = true)
    Page<Post> searchByKeywordOrderByLikes(String keyword, Pageable pageable);

    @Query(value = "SELECT * FROM post WHERE is_deleted = false AND MATCH(title, content) AGAINST(?1 IN BOOLEAN MODE) ORDER BY scrap DESC", nativeQuery = true)
    Page<Post> searchByKeywordOrderByScraps(String keyword, Pageable pageable);
    @Query("SELECT p FROM Post p WHERE p.good >= 1 AND p.isDeleted = false AND (:category IS NULL OR p.category = :category) ORDER BY p.good DESC ,p.id DESC LIMIT 12")
    List<Post> findTop12(String category);

    @Query("SELECT p FROM Post p WHERE p.good>= 1 AND p.isDeleted = false ORDER BY RAND() LIMIT 9")
    List<Post> findRandomTop();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Post p WHERE p.id =:id AND p.isDeleted = false")
    Optional<Post> findByIdWithLock(Long id);

    @Query(" SELECT p FROM Post p WHERE p.isDeleted = false " +
            "AND (:category IS NULL OR p.category = :category) " +
            "AND (:postIds IS NULL OR p.id NOT IN :postIds) " +
            "AND (:blockedMemberIds IS NULL OR p.member.id NOT IN :blockedMemberIds)")
    Page<Post> findAllByCategoryExcludingPostIds(@Param("category") String category, @Param("postIds") List<Long> postIds, @Param("blockedMemberIds") List<Long> blockedMemberIds, Pageable pageable);

    @Query(" SELECT p FROM Post p WHERE p.isDeleted = false " +
            "AND (:category IS NULL OR p.category = :category) " +
            "AND (:postIds IS NULL OR p.id NOT IN :postIds) " +
            "AND (:blockedMemberIds IS NULL OR p.member.id NOT IN :blockedMemberIds) " +
            "ORDER BY p.randomNumber ASC")
    Page<Post> findAllRandomized(@Param("category") String category, @Param("postIds") List<Long> postIds, @Param("blockedMemberIds") List<Long> blockedMemberIds, Pageable pageable);

    @Query(" SELECT p FROM Post p WHERE p.isDeleted = false " +
            "AND (:category IS NULL OR p.category = :category) " +
            "AND (:id IS NULL OR p.id < :id) " +
            "AND (:postIds IS NULL OR p.id NOT IN :postIds) " +
            "AND (:blockedMemberIds IS NULL OR p.member.id NOT IN :blockedMemberIds)")
    List<Post> findFilteredPosts(@Param("category") String category, @Param("id") Long id, @Param("postIds") List<Long> postIds, @Param("blockedMemberIds") List<Long> blockedMemberIds, Pageable pageable);

    @Modifying
    @Query("UPDATE Post p SET p.member = :targetMember WHERE p.member = :sourceMember")
    int transferMember(@Param("sourceMember") Member sourceMember, @Param("targetMember") Member targetMember);

    boolean existsByMember(Member member);

    @Query("SELECT COUNT(p) FROM Post p WHERE p.member = :member AND p.isDeleted = false")
    long countActiveByMember(@Param("member") Member member);

    @Query("SELECT COUNT(p) FROM Post p WHERE p.member = :member AND p.isDeleted = false AND p.createDate >= :since")
    long countActiveByMemberSince(@Param("member") Member member, @Param("since") java.time.LocalDateTime since);

    @Query("SELECT p FROM Post p LEFT JOIN FETCH p.member m WHERE p.isDeleted = false AND p.createDate >= :since AND p.replyCount <= :maxReplies ORDER BY p.createDate DESC")
    List<Post> findReplyCandidates(@Param("since") java.time.LocalDateTime since, @Param("maxReplies") long maxReplies, Pageable pageable);

    List<Post> findByMemberAndIsDeletedFalseOrderByIdDesc(Member member, Pageable pageable);

    long countByCategoryAndIsDeletedFalse(String category);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE Post p SET p.category = :target WHERE p.category IN :legacyCategories")
    int migrateCategories(@Param("legacyCategories") List<String> legacyCategories, @Param("target") String target);
}
