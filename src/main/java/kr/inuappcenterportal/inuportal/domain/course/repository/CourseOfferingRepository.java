package kr.inuappcenterportal.inuportal.domain.course.repository;

import kr.inuappcenterportal.inuportal.domain.course.dto.courseOffering.CourseOfferingIsuField;
import kr.inuappcenterportal.inuportal.domain.course.model.CourseOffering;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.Optional;
import java.util.List;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CourseOfferingRepository extends JpaRepository<CourseOffering, Long>, CourseOfferingRepositoryCustom {

    Optional<CourseOffering> findBySemesterIdAndSubjectNumber(Long semesterId, String subjectNumber);

    boolean existsBySemesterId(Long semesterId);

    @EntityGraph(attributePaths = {"course", "semester"})
    List<CourseOffering> findAllBySemesterId(Long semesterId);

    @EntityGraph(attributePaths = {"course", "semester"})
    List<CourseOffering> findAllByCourseCourseCodeIn(List<String> courseCodes);

    /**
     * 한 학기 개설강의 중 학수번호 앞 7자리(분반 제외)가 courseCodes 에 있는 것의 이수구분·이수영역 이름.
     */
    @Query("""
            select distinct new kr.inuappcenterportal.inuportal.domain.course.dto.courseOffering.CourseOfferingIsuField(
                o.subjectNumber, o.isuNameRaw, o.isuFldNameRaw)
            from CourseOffering o
            where o.semester.id = :semesterId
              and substring(o.subjectNumber, 1, 7) in :courseCodes
            """)
    List<CourseOfferingIsuField> findIsuFieldsBySemesterIdAndCourseCodes(
            @Param("semesterId") Long semesterId,
            @Param("courseCodes") Collection<String> courseCodes
    );
}
