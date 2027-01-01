package kr.inuappcenterportal.inuportal.domain.fire;

import kr.inuappcenterportal.inuportal.domain.fire.dto.FireRatingDto;
import kr.inuappcenterportal.inuportal.domain.fire.model.Fire;
import kr.inuappcenterportal.inuportal.domain.fire.repository.FireRepository;
import kr.inuappcenterportal.inuportal.domain.fire.service.FireService;
import kr.inuappcenterportal.inuportal.domain.member.model.Member;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyErrorCode;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.reactive.function.client.WebClient;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class FireServiceTest {

    @Mock
    private WebClient webClient;

    @Mock
    private FireRepository fireRepository;

    @InjectMocks
    private FireService fireService;

    @Test
    @DisplayName("타인이 생성한 횃불이 AI 이미지에 평점을 부여하려 하면 403 예외가 발생하고 상태를 변경하지 않는다")
    void rating_otherUserForbidden() {
        Member other = Member.builder().studentId("202000002").roles(List.of("ROLE_USER")).build();
        ReflectionTestUtils.setField(other, "id", 2L);

        Fire fire = Fire.builder().prompt("횃불이").requestId("req-1").memberId(1L).build();
        given(fireRepository.findByRequestId("req-1")).willReturn(Optional.of(fire));

        FireRatingDto dto = new FireRatingDto();
        ReflectionTestUtils.setField(dto, "req_id", "req-1");
        ReflectionTestUtils.setField(dto, "rating", 5);

        assertThatThrownBy(() -> fireService.rating(other, dto))
                .isInstanceOf(MyException.class)
                .extracting("errorCode")
                .isEqualTo(MyErrorCode.HAS_NOT_FIRE_AUTHORIZATION);

        assertThat(fire.getIsRated()).isFalse();
        verifyNoInteractions(webClient);
    }
}
