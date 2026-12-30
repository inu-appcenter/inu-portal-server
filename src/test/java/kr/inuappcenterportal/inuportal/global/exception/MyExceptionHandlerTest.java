package kr.inuappcenterportal.inuportal.global.exception;

import kr.inuappcenterportal.inuportal.global.dto.ResponseDto;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;

class MyExceptionHandlerTest {

    private final MyExceptionHandler handler = new MyExceptionHandler();

    @Test
    @DisplayName("처리되지 않은 예외는 500과 ResponseDto(-1, 일반 메시지)를 반환한다")
    void handleUnexpectedException_returnsSafe500Response() {
        ResponseEntity<ResponseDto<Integer>> response =
                handler.handleUnexpectedException(new RuntimeException("sensitive internal detail"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getData()).isEqualTo(-1);
        assertThat(response.getBody().getMsg()).isEqualTo("서버 내부 오류가 발생했습니다.");
    }
}
