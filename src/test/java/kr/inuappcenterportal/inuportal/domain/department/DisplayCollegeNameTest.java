package kr.inuappcenterportal.inuportal.domain.department;

import kr.inuappcenterportal.inuportal.domain.department.dto.SchoolDepartmentResponseDto;
import kr.inuappcenterportal.inuportal.domain.department.enums.College;
import kr.inuappcenterportal.inuportal.domain.department.enums.Department;
import kr.inuappcenterportal.inuportal.domain.department.model.SchoolDepartment;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;

class DisplayCollegeNameTest {

    @ParameterizedTest
    @CsvSource({
            "0000812, 데이터과학과, 경영대학",
            "0000817, 동북아국제통상전공, 동북아국제통상물류학부",
            "0000818, 스마트물류공학전공, 동북아국제통상물류학부",
            "0000832, IBE전공, 동북아국제통상물류학부",
            "0000707, 법학부, 법학부",
            "0000701, 경제학과(야), 글로벌정경대학"
    })
    @DisplayName("학과 응답에 홈페이지 기준 단과대 이름을 담는다")
    void displayCollegeName(String code, String name, String expected) {
        assertThat(toResponse(code, name).displayCollegeName()).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({
            "XAA0, 교양",
            "0000829, 반도체융합전공",
            "VEB1, HUSS(교류대학)"
    })
    @DisplayName("강의 구분, 연계전공, enum에 없는 학과는 null이다")
    void noDisplayCollegeName(String code, String name) {
        assertThat(toResponse(code, name).displayCollegeName()).isNull();
    }

    @ParameterizedTest
    @EnumSource(value = Department.class)
    @DisplayName("독립학부의 학과가 늘어나면 표시용 단과대 이름도 정해야 한다")
    void independentSchoolHasDisplayName(Department department) {
        College college = department.getCollegeName();
        if (college == College.NO_COLLEGE || college == College.LAW_NO_COLLEGE) {
            assertThat(department.getDisplayCollegeName()).isNotBlank();
        }
        assertThat(department.getDisplayCollegeName()).isNotEqualTo("단과대구분없음");
    }

    @Test
    @DisplayName("강의 검색에 쓰는 기존 단과대 분류는 그대로다")
    void searchCollegeIsUnchanged() {
        assertThat(Department.IBE.getCollegeName()).isEqualTo(College.NO_COLLEGE);
        assertThat(Department.LAW.getCollegeName()).isEqualTo(College.LAW_NO_COLLEGE);
    }

    private SchoolDepartmentResponseDto toResponse(String code, String name) {
        return SchoolDepartmentResponseDto.from(SchoolDepartment.create(code, name, 2026, "SECOND"));
    }
}
