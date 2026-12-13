package kr.inuappcenterportal.inuportal.domain.campusmap.service;

import kr.inuappcenterportal.inuportal.domain.campusmap.dto.res.CampusPlaceDepartmentResponse;
import kr.inuappcenterportal.inuportal.domain.campusmap.model.CampusPlace;
import kr.inuappcenterportal.inuportal.domain.department.enums.Department;
import kr.inuappcenterportal.inuportal.domain.department.model.SchoolDepartment;
import kr.inuappcenterportal.inuportal.domain.department.repository.SchoolDepartmentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Component
@RequiredArgsConstructor
public class CampusPlaceDepartmentResolver {

    private final SchoolDepartmentRepository schoolDepartmentRepository;

    public List<SchoolDepartment> loadActiveDepartments() {
        return schoolDepartmentRepository.findAllByActiveTrueOrderByNameAscCodeAsc();
    }

    public Map<String, Object> sanitizeAttributes(Map<String, Object> rawAttributes) {
        if (rawAttributes == null || rawAttributes.isEmpty()) {
            return new LinkedHashMap<>();
        }

        Map<String, Object> sanitized = new LinkedHashMap<>(rawAttributes);
        boolean hasDeptInputs = rawAttributes.containsKey("departmentCodes") || rawAttributes.containsKey("departments");
        if (!hasDeptInputs) {
            return sanitized;
        }

        List<SchoolDepartment> activeDepartments = loadActiveDepartments();
        List<CampusPlaceDepartmentResponse> resolved = resolveFromAttributes(rawAttributes, activeDepartments);

        List<String> codes = new ArrayList<>();
        List<Map<String, Object>> cleanedDepartments = new ArrayList<>();

        for (CampusPlaceDepartmentResponse item : resolved) {
            if (item.getCode() != null && !item.getCode().isBlank()) {
                codes.add(item.getCode());
            }
            Map<String, Object> deptMap = new LinkedHashMap<>();
            if (item.getCode() != null && !item.getCode().isBlank()) {
                deptMap.put("code", item.getCode());
            }
            deptMap.put("name", item.getName());
            deptMap.put("link", item.getHomepageUrl() != null ? item.getHomepageUrl() : "");
            cleanedDepartments.add(deptMap);
        }

        if (!codes.isEmpty()) {
            sanitized.put("departmentCodes", codes);
        } else {
            sanitized.remove("departmentCodes");
        }
        sanitized.put("departments", cleanedDepartments);
        return sanitized;
    }

    public List<CampusPlaceDepartmentResponse> resolveDepartmentsForPlace(
            CampusPlace place,
            List<SchoolDepartment> activeDepartments
    ) {
        if (place == null || place.getAttributes() == null || place.getAttributes().isEmpty()) {
            return List.of();
        }
        return resolveFromAttributes(place.getAttributes(), activeDepartments);
    }

    public List<CampusPlaceDepartmentResponse> resolveFromAttributes(
            Map<String, Object> attributes,
            List<SchoolDepartment> activeDepartments
    ) {
        if (attributes == null || attributes.isEmpty()) {
            return List.of();
        }

        Map<String, SchoolDepartment> byCode = new LinkedHashMap<>();
        Map<String, SchoolDepartment> byName = new LinkedHashMap<>();
        if (activeDepartments != null) {
            for (SchoolDepartment dept : activeDepartments) {
                if (dept.getCode() != null && !dept.getCode().isBlank()) {
                    byCode.putIfAbsent(dept.getCode(), dept);
                }
                if (dept.getName() != null && !dept.getName().isBlank()) {
                    byName.putIfAbsent(dept.getName(), dept);
                }
            }
        }

        List<CampusPlaceDepartmentResponse> results = new ArrayList<>();
        Set<String> seenKeys = new LinkedHashSet<>();

        Object rawCodes = attributes.get("departmentCodes");
        if (rawCodes instanceof List<?> codeList) {
            for (Object entry : codeList) {
                if (entry == null) continue;
                String code = String.valueOf(entry).trim();
                if (code.isBlank()) continue;
                SchoolDepartment matched = byCode.get(code);
                if (matched != null) {
                    addIfAbsent(results, seenKeys, toResponse(matched, null));
                }
            }
        }

        Object rawDepts = attributes.get("departments");
        if (rawDepts instanceof List<?> deptList) {
            for (Object entry : deptList) {
                String code = null;
                String name = null;
                String rawLink = null;

                if (entry instanceof String str) {
                    name = str.trim();
                } else if (entry instanceof Map<?, ?> map) {
                    Object codeObj = map.get("code");
                    Object nameObj = map.get("name");
                    Object linkObj = map.get("link");
                    code = codeObj != null ? String.valueOf(codeObj).trim() : null;
                    name = nameObj != null ? String.valueOf(nameObj).trim() : null;
                    rawLink = linkObj != null ? String.valueOf(linkObj).trim() : null;
                }

                SchoolDepartment matched = null;
                if (code != null && !code.isBlank()) {
                    matched = byCode.get(code);
                }
                if (matched == null && name != null && !name.isBlank()) {
                    matched = byName.get(name);
                }

                if (matched != null) {
                    addIfAbsent(results, seenKeys, toResponse(matched, rawLink));
                } else if (name != null && !name.isBlank()) {
                    Department enumDept = Department.fromApi(code, name);
                    if (enumDept == Department.UNKNOWN) {
                        enumDept = null;
                    }
                    String homepageUrl = resolveHomepageUrl(enumDept, rawLink);
                    String noticeUrl = enumDept != null ? nullToEmpty(enumDept.getNoticeUrl()) : "";
                    boolean noticeAvailable = enumDept != null && enumDept.isServiceAvailable();
                    addIfAbsent(results, seenKeys, CampusPlaceDepartmentResponse.builder()
                            .code(enumDept != null && enumDept.getDepartmentCode() != null ? enumDept.getDepartmentCode() : code)
                            .name(name)
                            .homepageUrl(homepageUrl)
                            .noticeUrl(noticeUrl)
                            .noticeAvailable(noticeAvailable)
                            .build());
                }
            }
        }

        return results;
    }

    private void addIfAbsent(
            List<CampusPlaceDepartmentResponse> results,
            Set<String> seenKeys,
            CampusPlaceDepartmentResponse item
    ) {
        String key = (item.getCode() != null && !item.getCode().isBlank())
                ? "code:" + item.getCode()
                : "name:" + item.getName();
        if (seenKeys.add(key)) {
            results.add(item);
        }
    }

    private CampusPlaceDepartmentResponse toResponse(SchoolDepartment dept, String fallbackLink) {
        Department noticeDept = dept.getResolvedNoticeDepartment();
        if (noticeDept == Department.UNKNOWN) {
            noticeDept = null;
        }
        return CampusPlaceDepartmentResponse.builder()
                .code(dept.getCode())
                .name(dept.getName())
                .homepageUrl(resolveHomepageUrl(noticeDept, fallbackLink))
                .noticeUrl(noticeDept != null ? nullToEmpty(noticeDept.getNoticeUrl()) : "")
                .noticeAvailable(noticeDept != null && noticeDept.isServiceAvailable())
                .build();
    }

    public String resolveHomepageUrl(Department dept, String fallbackLink) {
        if (dept != null) {
            String candidate = firstNonBlank(
                    dept.getNoticeUrl(),
                    dept.getCurriculumUrl(),
                    dept.getCourseOverviewUrl()
            );
            if (candidate != null) {
                try {
                    URI uri = URI.create(candidate);
                    if (uri.getScheme() != null && uri.getHost() != null) {
                        if ("www.inu.ac.kr".equalsIgnoreCase(uri.getHost())) {
                            return candidate;
                        }
                        return uri.getScheme() + "://" + uri.getHost();
                    }
                } catch (IllegalArgumentException ignored) {
                    // Fall through to clean fallback
                }
            }
        }
        return sanitizeExternalLink(fallbackLink);
    }

    public String sanitizeExternalLink(String rawLink) {
        if (rawLink == null || rawLink.isBlank()) {
            return "";
        }
        String trimmed = rawLink.trim();
        if (trimmed.toLowerCase().contains("example.com")) {
            return "";
        }
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            return trimmed;
        }
        return "";
    }

    private String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) {
                return v;
            }
        }
        return null;
    }

    private String nullToEmpty(String value) {
        return value != null ? value : "";
    }
}
