package kr.inuappcenterportal.inuportal.domain.reservation;

import kr.inuappcenterportal.inuportal.domain.member.model.Member;
import kr.inuappcenterportal.inuportal.domain.member.repository.MemberRepository;
import kr.inuappcenterportal.inuportal.domain.reservation.dto.ReservationDetail;
import kr.inuappcenterportal.inuportal.domain.reservation.dto.ReservationPreview;
import kr.inuappcenterportal.inuportal.domain.reservation.enums.ReservationStatus;
import kr.inuappcenterportal.inuportal.domain.reservation.implement.ReservationReader;
import kr.inuappcenterportal.inuportal.domain.reservation.model.Reservation;
import kr.inuappcenterportal.inuportal.domain.reservation.repository.ReservationRepository;
import kr.inuappcenterportal.inuportal.domain.reservation.service.ReservationService;
import kr.inuappcenterportal.inuportal.global.dto.ListResponseDto;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyErrorCode;
import kr.inuappcenterportal.inuportal.global.exception.ex.MyException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;

@ExtendWith(MockitoExtension.class)
class ReservationServiceSecurityTest {

    @Mock
    private ReservationRepository reservationRepository;

    @Mock
    private MemberRepository memberRepository;

    private Member member(Long id, String studentId, List<String> roles) {
        Member m = Member.builder().studentId(studentId).roles(roles).build();
        ReflectionTestUtils.setField(m, "id", id);
        return m;
    }

    private Reservation reservation(Long id, Long memberId, Long itemId) {
        Reservation r = Reservation.builder()
                .itemId(itemId)
                .memberId(memberId)
                .startDateTime(LocalDateTime.now().plusDays(1))
                .endDateTime(LocalDateTime.now().plusDays(2))
                .createdAt(LocalDateTime.now())
                .reservationStatus(ReservationStatus.PENDING)
                .phoneNumber("01012345678")
                .quantity(1)
                .build();
        ReflectionTestUtils.setField(r, "id", id);
        return r;
    }

    @Test
    @DisplayName("예약 상세 조회: 본인은 성공한다")
    void getDetail_ownerAllowed() {
        ReservationReader reader = new ReservationReader(reservationRepository, memberRepository);
        ReservationService service = new ReservationService(null, null, reader, null, null);
        Member owner = member(1L, "202000001", List.of("ROLE_USER"));
        Reservation res = reservation(10L, 1L, 5L);

        given(reservationRepository.findById(10L)).willReturn(Optional.of(res));
        given(memberRepository.findById(1L)).willReturn(Optional.of(owner));

        ReservationDetail detail = service.getDetail(10L, owner);
        assertThat(detail.getMemberId()).isEqualTo(1L);
        assertThat(detail.getStudentId()).isEqualTo("202000001");
    }

    @Test
    @DisplayName("예약 상세 조회: 관리자는 타인 예약을 조회할 수 있다")
    void getDetail_adminAllowed() {
        ReservationReader reader = new ReservationReader(reservationRepository, memberRepository);
        ReservationService service = new ReservationService(null, null, reader, null, null);
        Member owner = member(1L, "202000001", List.of("ROLE_USER"));
        Member admin = member(99L, "admin", List.of("ROLE_ADMIN"));
        Reservation res = reservation(10L, 1L, 5L);

        given(reservationRepository.findById(10L)).willReturn(Optional.of(res));
        given(memberRepository.findById(1L)).willReturn(Optional.of(owner));

        ReservationDetail detail = service.getDetail(10L, admin);
        assertThat(detail.getMemberId()).isEqualTo(1L);
    }

    @Test
    @DisplayName("예약 상세 조회: 타인 일반 회원은 403 예외가 발생한다")
    void getDetail_otherUserForbidden() {
        ReservationReader reader = new ReservationReader(reservationRepository, memberRepository);
        ReservationService service = new ReservationService(null, null, reader, null, null);
        Member other = member(2L, "202000002", List.of("ROLE_USER"));
        Reservation res = reservation(10L, 1L, 5L);

        given(reservationRepository.findById(10L)).willReturn(Optional.of(res));

        assertThatThrownBy(() -> service.getDetail(10L, other))
                .isInstanceOf(MyException.class)
                .extracting("errorCode")
                .isEqualTo(MyErrorCode.HAS_NOT_RESERVATION_AUTHORIZATION);
    }

    @Test
    @DisplayName("물품별 예약 목록 조회: 일반 회원은 403 NOT_ADMIN 예외가 발생한다")
    void getListByItemId_userForbidden() {
        ReservationReader reader = new ReservationReader(reservationRepository, memberRepository);
        ReservationService service = new ReservationService(null, null, reader, null, null);
        Member user = member(2L, "202000002", List.of("ROLE_USER"));

        assertThatThrownBy(() -> service.getListByItemId(5L, 1, user))
                .isInstanceOf(MyException.class)
                .extracting("errorCode")
                .isEqualTo(MyErrorCode.NOT_ADMIN);
    }

    @Test
    @DisplayName("물품별 예약 목록 조회: 관리자는 성공한다")
    void getListByItemId_adminAllowed() {
        ReservationReader reader = new ReservationReader(reservationRepository, memberRepository);
        ReservationService service = new ReservationService(null, null, reader, null, null);
        Member admin = member(99L, "admin", List.of("ROLE_ADMIN"));
        Member owner = member(1L, "202000001", List.of("ROLE_USER"));
        Reservation res = reservation(10L, 1L, 5L);

        given(reservationRepository.findListByItemId(eq(5L), any(Pageable.class)))
                .willReturn(new PageImpl<>(List.of(res)));
        given(memberRepository.findById(1L)).willReturn(Optional.of(owner));

        ListResponseDto<ReservationPreview> result = service.getListByItemId(5L, 1, admin);
        assertThat(result.getContents()).hasSize(1);
    }
}
