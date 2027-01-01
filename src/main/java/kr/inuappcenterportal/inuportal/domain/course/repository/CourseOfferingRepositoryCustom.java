package kr.inuappcenterportal.inuportal.domain.course.repository;

import kr.inuappcenterportal.inuportal.domain.course.dto.courseOffering.CourseOfferingSearchCondition;
import kr.inuappcenterportal.inuportal.domain.course.model.CourseOffering;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;

public interface CourseOfferingRepositoryCustom {

    Page<CourseOffering> search(CourseOfferingSearchCondition searchCondition, Pageable pageable);

    List<CourseOffering> findOpenOfferings(
            Long semesterId,
            String deptCode,
            String isuCode,
            String isuFldCode,
            String cnctrIsuCode,
            Boolean hussOnly,
            Boolean majorOnly,
            String keyword
    );
}
