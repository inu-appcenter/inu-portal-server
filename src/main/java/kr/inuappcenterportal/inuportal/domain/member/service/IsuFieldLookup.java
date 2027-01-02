package kr.inuappcenterportal.inuportal.domain.member.service;

import kr.inuappcenterportal.inuportal.domain.course.dto.courseOffering.CourseOfferingIsuField;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 비어 있는 이수영역을 같은 학기 개설강의로 채운다.
 *
 * 포털 성적에는 이수영역이 코드로만 내려와서, 웹이 이름을 못 정한 과목은 이수영역이 비어 들어온다.
 * 이수영역이 비면 교양필수 과목이 핵심교양(INU핵심…)인지 알 수 없다.
 * 한 가지로 정해지지 않으면 추정하지 않고 요청 값을 그대로 둔다.
 */
final class IsuFieldLookup {

    /** 학수번호 10자리 중 분반을 뺀 과목 코드 길이. 포털 성적의 과목 코드는 이 7자리다. */
    static final int COURSE_CODE_LENGTH = 7;

    /** 웹이 INU핵심 영역 중 하나로 좁히지 못했을 때 넣는 묶음 이름. 실제 이수영역이 아니다. */
    private static final String CORE_GENERAL_PLACEHOLDER = "INU핵심교양";

    private final Map<String, List<CourseOfferingIsuField>> offeringsByCode;

    IsuFieldLookup(List<CourseOfferingIsuField> offerings) {
        this.offeringsByCode = offerings.stream()
                .filter(offering -> toCode(offering.subjectNumber()) != null)
                .filter(offering -> !isBlank(offering.isuFldName()))
                .collect(Collectors.groupingBy(offering -> toCode(offering.subjectNumber())));
    }

    static boolean needsLookup(String courseCode, String isuFldName) {
        return toCode(courseCode) != null
                && (isBlank(isuFldName) || CORE_GENERAL_PLACEHOLDER.equals(isuFldName.trim()));
    }

    static String toCode(String courseCode) {
        if (courseCode == null || courseCode.trim().length() < COURSE_CODE_LENGTH) {
            return null;
        }
        return courseCode.trim().substring(0, COURSE_CODE_LENGTH);
    }

    String resolve(String courseCode, String isuName, String isuFldName) {
        if (!needsLookup(courseCode, isuFldName)) {
            return isuFldName;
        }

        List<String> names = offeringsByCode.getOrDefault(toCode(courseCode), List.of()).stream()
                .filter(offering -> isBlank(isuName)
                        || (offering.isuName() != null && offering.isuName().trim().equals(isuName.trim())))
                .map(offering -> offering.isuFldName().trim())
                .distinct()
                .toList();
        if (names.size() == 1) {
            return names.get(0);
        }
        return isBlank(isuFldName) ? null : isuFldName;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
