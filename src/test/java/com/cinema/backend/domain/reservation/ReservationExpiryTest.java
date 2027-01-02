/***
 * ReservationExpiryService.java(findExpiryTargetIds · expireOne)의 만료 스케줄러 세부 설계(D-64, 7-4) 통합
 * 테스트를 담당하는 클래스
 * [AI 초안] 7-4 만료 스케줄러 테스트 작성 (ReservationOnlinePaymentTest.java · PaymentConfirmTest.java 구조 참고)
 * - 클래스에 @Transactional을 붙인다: ReservationExpiryScheduler가 테스트 실행 중에도 1분마다 실제로 동작하는데
 *   (D-64 결정 6, "테스트에서도 스케줄러는 켜 둠"), @Transactional이 없으면 이 테스트가 커밋한 데이터를 스케줄러가
 *   먼저 처리해버릴 수 있어 검증 시점의 상태가 매번 달라진다. @Transactional로 테스트 데이터를 커밋하지 않으면
 *   스케줄러(별도 트랜잭션)에게 보이지 않으므로 결과가 항상 같다(D-37 규칙 1의 롤백 목적과 별개로 이 이유가 더 크다).
 * - 테스트 데이터는 ReservationOnlinePaymentTest와 같은 방식으로 실제 서비스 메서드로 만든다.
 * - 기한 경과는 reservations.expires_at을 고치지 않고, findExpiryTargetIds() · expireOne()에 넘기는 now
 *   인자를 실제 결제 기한(10분, application.properties) 이후로 주어서 만든다(예: 지금 + 11분).
 * - IN_PROGRESS 결제를 만들 때는 SQL이 아니라 운영 코드의 엔티티 메서드 Payment.startConfirm()을 사용한다.
 * - FakePaymentGateway는 TestcontainersConfiguration에 @Primary로 등록되어 있어 그대로 주입받아 쓰고,
 *   다른 테스트의 호출 횟수가 섞이지 않도록 @BeforeEach에서 reset()한다(PaymentConfirmTest와 같은 방식).
 * - expireOne() 호출 뒤에는 EntityManager flush() · clear()로 영속성 컨텍스트를 비우고 다시 조회한다.
 *   같은 트랜잭션(클래스 @Transactional) 안에서 캐시된(1차 캐시) 객체가 아니라 실제로 바뀐 값을 확인하기 위해서다.
 * 작성이력
 * -2027-01-01: 파일 생성 및 작성
 * -2027-01-02: 7-5(예매 취소 시 환불, D-64)에 따라 취소 호출을 ReservationService의 옛 메서드에서
 *              ReservationCancelService의 같은 이름 메서드로 이관(기대 결과는 그대로임) [AI 초안]
 ***/
package com.cinema.backend.domain.reservation;

import com.cinema.backend.TestcontainersConfiguration;
import com.cinema.backend.domain.member.Member;
import com.cinema.backend.domain.member.MemberRepository;
import com.cinema.backend.domain.member.MemberService;
import com.cinema.backend.domain.movie.MovieService;
import com.cinema.backend.domain.payment.Payment;
import com.cinema.backend.domain.payment.PaymentConfirmService;
import com.cinema.backend.domain.payment.PaymentRepository;
import com.cinema.backend.domain.payment.gateway.FakePaymentGateway;
import com.cinema.backend.domain.reservation.dto.OnlineReservationResponse;
import com.cinema.backend.domain.reservation.dto.ReservationResponse;
import com.cinema.backend.domain.screen.ScreenService;
import com.cinema.backend.domain.screen.SeatGradeService;
import com.cinema.backend.domain.screen.SeatService;
import com.cinema.backend.domain.showtime.ShowtimeService;
import com.cinema.backend.global.exception.ConflictException;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Limit;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// 스케줄러가 테스트 중에도 동작하므로 @Transactional로 테스트 데이터를 커밋하지 않아 결과를 항상 같게 만든다 (파일 머리 주석 참고)
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@Transactional
class ReservationExpiryTest {

    @Autowired private ReservationExpiryService reservationExpiryService;
    @Autowired private ReservationService reservationService;
    @Autowired private ReservationCancelService reservationCancelService;
    @Autowired private PaymentConfirmService paymentConfirmService;
    @Autowired private FakePaymentGateway fakePaymentGateway;

    @Autowired private ReservationRepository reservationRepository;
    @Autowired private ReservationSeatRepository reservationSeatRepository;
    @Autowired private PaymentRepository paymentRepository;

    @Autowired private MovieService movieService;
    @Autowired private ScreenService screenService;
    @Autowired private SeatGradeService seatGradeService;
    @Autowired private SeatService seatService;
    @Autowired private ShowtimeService showtimeService;
    @Autowired private MemberService memberService;
    @Autowired private MemberRepository memberRepository;

    @Autowired private EntityManager entityManager;

    private static final String MOVIE_NAME = "만료스케줄러테스트 영화";

    private Long screenId;
    private Long paidGradeId;
    private Long showtimeId;
    private String ownerEmail;
    private String otherEmail;
    private String staffEmail;
    private Long targetMemberId;

    @BeforeEach
    void setUp() {

        fakePaymentGateway.reset();

        // 영화: 공개(ACTIVE) · 상영 중, 상영관: 생성 시 CLOSED이므로 ACTIVE로 변경 (ReservationOnlinePaymentTest와 같은 방식)
        Long movieId = movieService.createMovie(MOVIE_NAME, null, null, null, 120).getId();
        movieService.updateMovie(movieId, MOVIE_NAME, null, "SHOWING", "ACTIVE", null, null, 120);

        screenId = createActiveScreen("만료스케줄러테스트관");
        paidGradeId = seatGradeService.createSeatGrade("만료스케줄러테스트-일반", 10000, null).getId();

        // 상영 일정: 2099년(D-37), 활성화
        showtimeId = showtimeService.createShowtime(movieId, screenId, at(1, 13, 0)).getId();
        showtimeService.updateShowtimeStatus(showtimeId, "ACTIVE");

        ownerEmail = "expiry-owner@test.com";
        memberService.createMember(ownerEmail, "password1234", "만료테스트회원");
        verifyEmail(ownerEmail);

        otherEmail = "expiry-other@test.com";
        memberService.createMember(otherEmail, "password1234", "만료테스트다른회원");
        verifyEmail(otherEmail);

        // 매표소 시나리오에서 쓰는 직원 · 대상 회원 (ReservationOnlinePaymentTest와 같은 준비 방식)
        staffEmail = "expiry-staff@test.com";
        Long staffId = memberService.createMember(staffEmail, "password1234", "만료테스트직원").getId();
        memberService.updateMember(staffId, "만료테스트직원", "STAFF", false);

        targetMemberId = memberService.createMember(
                "expiry-target@test.com", "password1234", "만료테스트대상").getId();
    }

    @Test
    @DisplayName("대상 조회: 기한이 지난 PENDING 예약은 포함되고, 기한이 지나지 않은 PENDING 예약은 제외된다")
    void findExpiryTargetIds_pendingReservation_includedOnlyAfterDeadline() {

        Long seatId = createPaidSeat("A");
        OnlineReservationResponse response = reservationService.createOnlineReservation(
                ownerEmail, showtimeId, List.of(seatId));

        LocalDateTime beforeDeadline = LocalDateTime.now();
        assertThat(reservationExpiryService.findExpiryTargetIds(beforeDeadline))
                .doesNotContain(response.getId());

        LocalDateTime afterDeadline = LocalDateTime.now().plusMinutes(11);
        assertThat(reservationExpiryService.findExpiryTargetIds(afterDeadline))
                .contains(response.getId());
    }

    @Test
    @DisplayName("대상 조회: 확정(CONFIRMED) · 취소(CANCELED) 예약은 기한이 지나도 제외된다")
    void findExpiryTargetIds_confirmedAndCanceledReservations_excludedRegardlessOfDeadline() {

        Long confirmedSeatId = createPaidSeat("A");
        ReservationResponse confirmed = reservationService.createBoxOfficeMemberReservation(
                staffEmail, targetMemberId, showtimeId, List.of(confirmedSeatId));

        Long canceledSeatId = createPaidSeat("B");
        OnlineReservationResponse canceledSource = reservationService.createOnlineReservation(
                ownerEmail, showtimeId, List.of(canceledSeatId));
        reservationCancelService.cancelMyReservation(ownerEmail, canceledSource.getId());

        LocalDateTime afterDeadline = LocalDateTime.now().plusMinutes(11);
        List<Long> targets = reservationExpiryService.findExpiryTargetIds(afterDeadline);

        assertThat(targets).doesNotContain(confirmed.getId(), canceledSource.getId());
    }

    @Test
    @DisplayName("대상 조회: 승인 진행 중(IN_PROGRESS)인 결제가 있는 PENDING 예약은 제외된다")
    void findExpiryTargetIds_pendingReservationWithInProgressPayment_excluded() {

        Long seatId = createPaidSeat("A");
        OnlineReservationResponse response = reservationService.createOnlineReservation(
                ownerEmail, showtimeId, List.of(seatId));

        paymentOf(response.getId()).startConfirm("payment-key-in-progress");

        LocalDateTime afterDeadline = LocalDateTime.now().plusMinutes(11);
        assertThat(reservationExpiryService.findExpiryTargetIds(afterDeadline))
                .doesNotContain(response.getId());
    }

    @Test
    @DisplayName("대상 조회: 기한이 오래된 예약부터 반환되고, limit을 주면 가장 오래된 건만 반환된다")
    void findExpiryTargetIds_returnsOldestFirst_andLimitRestrictsToOldest() {

        Long olderSeatId = createPaidSeat("A");
        OnlineReservationResponse older = reservationService.createOnlineReservation(
                ownerEmail, showtimeId, List.of(olderSeatId));

        Long newerSeatId = createPaidSeat("B");
        OnlineReservationResponse newer = reservationService.createOnlineReservation(
                otherEmail, showtimeId, List.of(newerSeatId));

        LocalDateTime afterDeadline = LocalDateTime.now().plusMinutes(11);

        assertThat(reservationExpiryService.findExpiryTargetIds(afterDeadline))
                .containsExactly(older.getId(), newer.getId());

        List<Long> limited = reservationRepository.findExpiredPendingIds(
                Reservation.ReservationStatus.PENDING,
                Payment.PaymentStatus.IN_PROGRESS,
                afterDeadline,
                Limit.of(1)
        );
        assertThat(limited).containsExactly(older.getId());
    }

    @Test
    @DisplayName("한 건 처리: 기한이 지난 PENDING 예약 → true, 예약 EXPIRED, 좌석 비활성, READY 결제는 FAILED(EXPIRED)로 바뀐다")
    void expireOne_expiredPendingReservation_expiresReservationAndFailsReadyPayment() {

        Long seatId = createPaidSeat("A");
        OnlineReservationResponse response = reservationService.createOnlineReservation(
                ownerEmail, showtimeId, List.of(seatId));

        boolean expired = reservationExpiryService.expireOne(
                response.getId(), LocalDateTime.now().plusMinutes(11));

        entityManager.flush();
        entityManager.clear();

        assertThat(expired).isTrue();

        Reservation reservation = reservationRepository.findById(response.getId()).orElseThrow();
        assertThat(reservation.getReservationStatus()).isEqualTo(Reservation.ReservationStatus.EXPIRED);

        assertThat(reservationSeatRepository.existsByShowtimeIdAndSeatIdAndActiveTrue(showtimeId, seatId))
                .isFalse();

        Payment payment = paymentOf(response.getId());
        assertThat(payment.getPaymentStatus()).isEqualTo(Payment.PaymentStatus.FAILED);
        assertThat(payment.getFailureCode()).isEqualTo("EXPIRED");
    }

    @Test
    @DisplayName("한 건 처리: 기한이 지나지 않은 PENDING 예약 → false, 예약 PENDING · 결제 READY 그대로")
    void expireOne_pendingReservationBeforeDeadline_doesNotExpire() {

        Long seatId = createPaidSeat("A");
        OnlineReservationResponse response = reservationService.createOnlineReservation(
                ownerEmail, showtimeId, List.of(seatId));

        // 재확인 조건(expiresAt.isAfter(now))의 부등호를 거꾸로 쓰면 이 테스트 또는 위 5번(기한 지남 → true) 중
        // 하나가 반드시 실패한다 — 두 테스트가 재확인 로직의 방향을 서로 검증하는 한 쌍이다.
        boolean expired = reservationExpiryService.expireOne(response.getId(), LocalDateTime.now());

        entityManager.flush();
        entityManager.clear();

        assertThat(expired).isFalse();

        Reservation reservation = reservationRepository.findById(response.getId()).orElseThrow();
        assertThat(reservation.getReservationStatus()).isEqualTo(Reservation.ReservationStatus.PENDING);

        Payment payment = paymentOf(response.getId());
        assertThat(payment.getPaymentStatus()).isEqualTo(Payment.PaymentStatus.READY);
    }

    @Test
    @DisplayName("한 건 처리: 이미 확정(CONFIRMED)인 예약 → false, 상태는 그대로")
    void expireOne_confirmedReservation_doesNotChange() {

        Long seatId = createPaidSeat("A");
        ReservationResponse response = reservationService.createBoxOfficeMemberReservation(
                staffEmail, targetMemberId, showtimeId, List.of(seatId));

        boolean expired = reservationExpiryService.expireOne(
                response.getId(), LocalDateTime.now().plusMinutes(11));

        entityManager.flush();
        entityManager.clear();

        assertThat(expired).isFalse();

        Reservation reservation = reservationRepository.findById(response.getId()).orElseThrow();
        assertThat(reservation.getReservationStatus()).isEqualTo(Reservation.ReservationStatus.CONFIRMED);
    }

    @Test
    @DisplayName("한 건 처리: 승인 진행 중(IN_PROGRESS)인 결제가 있으면 → false, 예약 PENDING · 결제 IN_PROGRESS 그대로")
    void expireOne_pendingReservationWithInProgressPayment_skipsAndKeepsStates() {

        Long seatId = createPaidSeat("A");
        OnlineReservationResponse response = reservationService.createOnlineReservation(
                ownerEmail, showtimeId, List.of(seatId));

        paymentOf(response.getId()).startConfirm("payment-key-skip");

        boolean expired = reservationExpiryService.expireOne(
                response.getId(), LocalDateTime.now().plusMinutes(11));

        entityManager.flush();
        entityManager.clear();

        assertThat(expired).isFalse();

        Reservation reservation = reservationRepository.findById(response.getId()).orElseThrow();
        assertThat(reservation.getReservationStatus()).isEqualTo(Reservation.ReservationStatus.PENDING);

        Payment payment = paymentOf(response.getId());
        assertThat(payment.getPaymentStatus()).isEqualTo(Payment.PaymentStatus.IN_PROGRESS);
    }

    @Test
    @DisplayName("한 건 처리: 존재하지 않는 예약 id → IllegalStateException")
    void expireOne_unknownReservationId_throwsIllegalStateException() {

        assertThatThrownBy(() -> reservationExpiryService.expireOne(-1L, LocalDateTime.now()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("존재하지 않는 예약정보입니다");
    }

    @Test
    @DisplayName("만료 후 좌석 반환: 같은 좌석을 다른 회원이 다시 예약할 수 있다")
    void expireOne_afterExpiry_sameSeatCanBeReservedByAnotherMember() {

        Long seatId = createPaidSeat("A");
        OnlineReservationResponse first = reservationService.createOnlineReservation(
                ownerEmail, showtimeId, List.of(seatId));

        reservationExpiryService.expireOne(first.getId(), LocalDateTime.now().plusMinutes(11));

        entityManager.flush();
        entityManager.clear();

        OnlineReservationResponse second = reservationService.createOnlineReservation(
                otherEmail, showtimeId, List.of(seatId));

        assertThat(second.getReservationStatus()).isEqualTo(Reservation.ReservationStatus.PENDING);
        assertThat(reservationSeatRepository.countByShowtimeIdAndSeatIdAndActiveTrue(showtimeId, seatId))
                .isEqualTo(1);
    }

    @Test
    @DisplayName("만료 후 같은 주문으로 승인 요청 → ConflictException(처리할 수 없는 결제), 가짜 PG confirm 호출 없음")
    void expireOne_afterExpiry_reConfirmSameOrder_rejectsAsConflictWithoutCallingGateway() {

        Long seatId = createPaidSeat("A");
        OnlineReservationResponse response = reservationService.createOnlineReservation(
                ownerEmail, showtimeId, List.of(seatId));

        reservationExpiryService.expireOne(response.getId(), LocalDateTime.now().plusMinutes(11));

        entityManager.flush();
        entityManager.clear();

        // expireOne()이 READY였던 결제를 이미 FAILED로 바꿔놓았으므로, PaymentTxService.prepareConfirm()의
        // 결제 상태 검사(READY가 아니면 거부)가 예약 기한 검사보다 먼저 걸려 "처리할 수 없는 결제입니다."로 거부된다.
        // (PaymentConfirmTest의 "결제 기한이 지난 뒤 승인" 시나리오는 결제를 FAILED로 바꾸지 않고 expires_at만
        // 과거로 수정하므로 결제가 READY로 남아 있어 예약 기한 검사 쪽 메시지가 나온다 — 같은 ConflictException이라도
        // 선행 조건이 달라 거부 이유가 다름)
        assertThatThrownBy(() -> paymentConfirmService.confirm(
                ownerEmail, response.getOrderId(), "payment-key-after-expiry", response.getTotalPrice()))
                .isInstanceOf(ConflictException.class)
                .hasMessage("처리할 수 없는 결제입니다.");

        assertThat(fakePaymentGateway.getConfirmCallCount()).isZero();
    }

    // 결제 조회 전용 리포지토리 메서드를 추가하지 않고, findAll() 결과를 예약 id로 걸러 확인한다
    // (ReservationOnlinePaymentTest의 paymentsOf()와 같은 방식, 이 파일에서는 예약당 결제가 항상 1건이라 findFirst())
    private Payment paymentOf(Long reservationId) {

        return paymentRepository.findAll().stream()
                .filter(payment -> payment.getReservation().getId().equals(reservationId))
                .findFirst()
                .orElseThrow();
    }

    // 테스트용 좌석 생성: 시나리오마다 같은 상영관 안에서 겹치지 않는 좌석이 필요해 행(row)을 호출부에서 받음
    private Long createPaidSeat(String row) {

        return seatService.createSeat(screenId, paidGradeId, row, 1, null).getId();
    }

    // 테스트용 상영관 생성: 생성 시 CLOSED이므로 ACTIVE로 변경 (ReservationOnlinePaymentTest와 같은 방식)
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

    // 2099년 기준 시각 (엔티티가 과거 시각을 거부하므로 먼 미래 날짜 사용, ReservationOnlinePaymentTest와 같은 방식)
    private LocalDateTime at(int day, int hour, int minute) {

        return LocalDateTime.of(2099, 1, day, hour, minute);
    }
}
