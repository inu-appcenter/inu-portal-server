package kr.inuappcenterportal.inuportal.domain.course.service;

import kr.inuappcenterportal.inuportal.domain.course.dto.courseMeeting.CourseMeetingResponseDto;
import kr.inuappcenterportal.inuportal.domain.course.enums.courseOffering.DayOfWeek;
import kr.inuappcenterportal.inuportal.domain.course.model.CourseMeeting;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CourseMeetingServiceTest {

    private final CourseMeetingService service = new CourseMeetingService(null, null, null);

    private CourseMeeting meeting(Long id, String location, String seq, String code, DayOfWeek day, LocalTime start, LocalTime end) {
        CourseMeeting m = mock(CourseMeeting.class);
        when(m.getId()).thenReturn(id);
        when(m.getLocation()).thenReturn(location);
        when(m.getSequence()).thenReturn(seq);
        when(m.getLectmCode()).thenReturn(code);
        when(m.getDay()).thenReturn(day);
        when(m.getStartTime()).thenReturn(start);
        when(m.getEndTime()).thenReturn(end);
        return m;
    }

    @Test
    @DisplayName("요일이나 시작 시간이 null이어도 NPE 없이 정렬한다")
    void mergeContinuousMeetings_handlesNullDayAndStartTime() {
        CourseMeeting nullDay = meeting(1L, "7호관", "1", "1", null, null, null);
        CourseMeeting valid = meeting(2L, "7호관", "2", "2", DayOfWeek.MONDAY, LocalTime.of(9, 0), LocalTime.of(10, 0));

        List<CourseMeetingResponseDto> merged = service.mergeContinuousMeetings(List.of(nullDay, valid));

        assertThat(merged).hasSize(2);
        assertThat(merged.get(0).day()).isEqualTo(DayOfWeek.MONDAY);
        assertThat(merged.get(1).day()).isNull();
    }

    @Test
    @DisplayName("15분 간격 이내는 연강으로 병합하고 16분 간격은 분리한다")
    void mergeContinuousMeetings_gapBoundary() {
        CourseMeeting m1 = meeting(1L, "7호관", "1", "1A", DayOfWeek.TUESDAY, LocalTime.of(9, 0), LocalTime.of(10, 0));
        CourseMeeting m2 = meeting(2L, "7호관", "2", "1B", DayOfWeek.TUESDAY, LocalTime.of(10, 15), LocalTime.of(11, 15));
        CourseMeeting m3 = meeting(3L, "7호관", "3", "2A", DayOfWeek.TUESDAY, LocalTime.of(11, 31), LocalTime.of(12, 30));

        List<CourseMeetingResponseDto> merged = service.mergeContinuousMeetings(List.of(m1, m2, m3));

        assertThat(merged).hasSize(2);
        assertThat(merged.get(0).startTime()).isEqualTo(LocalTime.of(9, 0));
        assertThat(merged.get(0).endTime()).isEqualTo(LocalTime.of(11, 15));
        assertThat(merged.get(1).startTime()).isEqualTo(LocalTime.of(11, 31));
    }
}
