package kr.inuappcenterportal.inuportal.domain.course.dto.courseOffering;

/**
 * 개설강의의 이수구분·이수영역 이름만 뽑은 조회 결과.
 */
public record CourseOfferingIsuField(
        String subjectNumber,
        String isuName,
        String isuFldName
) {
}
