/***
 * ReservationService.createOnlineReservation()의 결제 기한 · 결제 생성(D-64, 7-1) 통합 테스트를 담당하는 클래스
 * [AI 초안] 7-1 테스트 수정 · 추가 (ReservationConditionTest.java 구조 참고)
 * - 결제 조회는 PaymentRepository에 새 메서드를 추가하지 않고 findAll() 결과를 예약 id로 걸러 확인함
 * - expiresAt 범위 검증은 시계를 조작하지 않고 호출 전후 시각 + 설정 분(@Value)으로 범위를 잡음
 * 작성이력
 * -2026-12-23: 파일 생성 및 작성
 ***/
package com.cinema.backend.domain.reservation;

import com.cinema.backend.TestcontainersConfiguration;
import com.cinema.backend.domain.member.Member;
import com.cinema.backend.domain.member.MemberRepository;
import com.cinema.backend.domain.member.MemberService;
import com.cinema.backend.domain.movie.MovieService;
import com.cinema.backend.domain.payment.Payment;
import com.cinema.backend.domain.payment.PaymentRepository;
import com.cinema.backend.domain.reservation.dto.OnlineReservationResponse;
import com.cinema.backend.domain.reservation.dto.ReservationResponse;
import com.cinema.backend.domain.screen.ScreenService;
import com.cinema.backend.domain.screen.SeatGradeService;
import com.cinema.backend.domain.screen.SeatService;
import com.cinema.backend.domain.showtime.ShowtimeService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
@Transactional
class ReservationOnlinePaymentTest {

    @Autowired private ReservationService reservationService;
    @Autowired private PaymentRepository paymentRepository;
    @Autowired private MovieService movieService;
    @Autowired private ScreenService screenService;
    @Autowired private SeatGradeService seatGradeService;
    @Autowired private SeatService seatService;
    @Autowired private ShowtimeService showtimeService;
    @Autowired private MemberService memberService;
    @Autowired private MemberRepository memberRepository;

    @Value("${cinema.reservation.payment-hold-minutes}")
    private int paymentHoldMinutes;

    private static final String MOVIE_NAME = "결제테스트 영화";

    private Long screenId;
    private Long paidSeatId;  // 결제테스트-일반, 기준 가격 10000원
    private Long freeSeatId;  // 결제테스트-무료, 기준 가격 0원
    private Long showtimeId;  // 활성화된 상영 일정 (2099-01-01 13:00)
    private String memberEmail;
    private String staffEmail;
    private Long targetMemberId;

    @BeforeEach
    void setUp() {

        // 영화: 공개(ACTIVE) · 상영 중 (ReservationConditionTest와 같은 준비 방식)
        Long movieId = movieService.createMovie(MOVIE_NAME, null, null, null, 120).getId();
        movieService.updateMovie(movieId, MOVIE_NAME, null, "SHOWING", "ACTIVE", null, null, 120);

        // 상영관: 생성 시 CLOSED이므로 ACTIVE로 변경
        screenId = createActiveScreen("결제테스트관");

        Long paidGradeId = seatGradeService.createSeatGrade("결제테스트-일반", 10000, null).getId();
        Long freeGradeId = seatGradeService.createSeatGrade("결제테스트-무료", 0, null).getId();
        paidSeatId = seatService.createSeat(screenId, paidGradeId, "A", 1, null).getId();
        freeSeatId = seatService.createSeat(screenId, freeGradeId, "B", 1, null).getId();

        // 상영 일정: 2099년(D-37), 활성화
        showtimeId = showtimeService.createShowtime(movieId, screenId, at(1, 13, 0)).getId();
        showtimeService.updateShowtimeStatus(showtimeId, "ACTIVE");

        memberEmail = "payment-member@test.com";
        memberService.createMember(memberEmail, "password1234", "결제테스트회원");
        verifyEmail(memberEmail);

        // 매표소 시나리오(3 · 4번)에서 쓰는 직원 · 대상 회원 (ReservationBoxOfficeTest와 같은 준비 방식)
        staffEmail = "payment-staff@test.com";
        Long staffId = memberService.createMember(staffEmail, "password1234", "결제테스트직원").getId();
        memberService.updateMember(staffId, "결제테스트직원", "STAFF", false);

        targetMemberId = memberService.createMember(
                "payment-target@test.com", "password1234", "결제테스트대상").getId();
    }

    @Test
    @DisplayName("유료 온라인 예약: 결제 대기 상태로 저장되고 결제 기한 · 주문 정보가 채워지며 결제(READY · TOSS)가 함께 생성된다")
    void createOnlineReservation_paidSeat_pendingWithExpiresAtAndReadyPayment() {

        LocalDateTime beforeCall = LocalDateTime.now();
        OnlineReservationResponse response = reservationService.createOnlineReservation(
                memberEmail, showtimeId, List.of(paidSeatId));
        LocalDateTime afterCall = LocalDateTime.now();

        assertThat(response.getReservationStatus()).isEqualTo(Reservation.ReservationStatus.PENDING);
        assertThat(response.getTotalPrice()).isGreaterThan(0);
        assertThat(response.getOrderId()).isNotNull();
        assertThat(response.getOrderName())
                .contains(MOVIE_NAME)
                .contains("1매");
        assertThat(response.getExpiresAt()).isBetween(
                beforeCall.plusMinutes(paymentHoldMinutes), afterCall.plusMinutes(paymentHoldMinutes));

        List<Payment> payments = paymentRepository.findAll().stream()
                .filter(payment -> payment.getReservation().getId().equals(response.getId()))
                .toList();

        assertThat(payments).hasSize(1);
        Payment payment = payments.get(0);
        assertThat(payment.getPaymentStatus()).isEqualTo(Payment.PaymentStatus.READY);
        assertThat(payment.getAmount()).isEqualTo(response.getTotalPrice());
        assertThat(payment.getOrderId()).isEqualTo(response.getOrderId());
        assertThat(payment.getProvider()).isEqualTo(Payment.Provider.TOSS);
    }

    @Test
    @DisplayName("무료(0원) 온라인 예약: 결제 없이 즉시 확정되고 주문 정보 · 결제 기한은 모두 비어 있다")
    void createOnlineReservation_freeSeat_confirmedWithoutPayment() {

        OnlineReservationResponse response = reservationService.createOnlineReservation(
                memberEmail, showtimeId, List.of(freeSeatId));

        assertThat(response.getReservationStatus()).isEqualTo(Reservation.ReservationStatus.CONFIRMED);
        assertThat(response.getTotalPrice()).isZero();
        assertThat(response.getOrderId()).isNull();
        assertThat(response.getOrderName()).isNull();
        assertThat(response.getExpiresAt()).isNull();

        assertThat(paymentsOf(response.getId())).isEmpty();
    }

    @Test
    @DisplayName("매표소 대리 예약: 결제 기한 없이 즉시 확정되고 결제는 생성되지 않는다")
    void createBoxOfficeMemberReservation_confirmedWithoutExpiresAtAndPayment() {

        ReservationResponse response = reservationService.createBoxOfficeMemberReservation(
                staffEmail, targetMemberId, showtimeId, List.of(paidSeatId));

        assertThat(response.getReservationStatus()).isEqualTo(Reservation.ReservationStatus.CONFIRMED);
        assertThat(response.getExpiresAt()).isNull();

        assertThat(paymentsOf(response.getId())).isEmpty();
    }

    @Test
    @DisplayName("매표소 현장 판매: 결제 기한 없이 즉시 확정되고 결제는 생성되지 않는다")
    void createBoxOfficeWalkInReservation_confirmedWithoutExpiresAtAndPayment() {

        ReservationResponse response = reservationService.createBoxOfficeWalkInReservation(
                staffEmail, showtimeId, List.of(paidSeatId));

        assertThat(response.getReservationStatus()).isEqualTo(Reservation.ReservationStatus.CONFIRMED);
        assertThat(response.getExpiresAt()).isNull();

        assertThat(paymentsOf(response.getId())).isEmpty();
    }

    // 결제 조회 전용 리포지토리 메서드를 추가하지 않고, findAll() 결과를 예약 id로 걸러 확인한다
    private List<Payment> paymentsOf(Long reservationId) {

        return paymentRepository.findAll().stream()
                .filter(payment -> payment.getReservation().getId().equals(reservationId))
                .toList();
    }

    // 테스트용 상영관 생성: 생성 시 CLOSED이므로 ACTIVE로 변경 (ReservationConditionTest와 같은 방식)
    private Long createActiveScreen(String name) {

        Long id = screenService.createScreen(name).getId();
        screenService.updateScreen(id, name, "ACTIVE");
        return id;
    }

    // 생성 직후 이메일 인증 완료 상태로 변경 (createOnlineReservation()의 이메일 인증 검사, D-61 보완)
    private void verifyEmail(String email) {

        Member member = memberRepository.findByEmail(email);
        member.updateEmailVerified(true);
        memberRepository.save(member);
    }

    // 2099년 기준 시각 (엔티티가 과거 시각을 거부하므로 먼 미래 날짜 사용, ReservationConditionTest와 같은 방식)
    private LocalDateTime at(int day, int hour, int minute) {

        return LocalDateTime.of(2099, 1, day, hour, minute);
    }
}
