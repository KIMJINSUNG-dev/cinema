/***
 * PaymentConfirmService.confirm()의 결제 승인 흐름(D-64, 7-3 ①~④) 통합 테스트를 담당하는 클래스
 * [AI 초안] 7-3 ⑤ 테스트용 가짜 PG + 결제 승인 테스트 작성
 * - 클래스에 @Transactional을 붙이지 않는다: 서비스 안의 트랜잭션 1(prepareConfirm)과 2(completeConfirm 등)가
 *   각각 실제로 커밋되는 동작(멱등성 검사 · 보상 취소 유도)을 확인해야 하기 때문이다(ReservationConcurrencyTest와 같은 이유).
 * - 테스트 데이터는 ReservationOnlinePaymentTest와 같은 방식으로 실제 서비스 메서드로 만들고,
 *   정리는 ReservationConcurrencyTest와 같은 방식(@AfterEach에서 외래 키 역순 deleteAllInBatch)으로 한다.
 * - FakePaymentGateway는 TestcontainersConfiguration에 @Primary로 등록되어 있어 그대로 주입받아 쓴다.
 * - 결제 기한 경과(13번)는 개발자가 허용한 예외로 JdbcTemplate을 직접 사용한다(D-37 규칙 2 예외).
 * 작성이력
 * -2026-12-30: 파일 생성 및 작성
 * -2026-12-30: 리뷰 반영 — 1번(승인 성공)에서 PG가 받은 paymentKey · orderId · amount 확인 추가,
 *              5번(보상 취소 성공)에서 cancel이 받은 paymentKey 확인 추가
 * -2027-01-02: 7-5(예매 취소 시 환불, D-64)에 따라 취소 호출을 ReservationService의 옛 메서드에서
 *              ReservationCancelService의 같은 이름 메서드로 이관. 취소 시 READY 결제가 FAILED가 되므로
 *              '예약을 취소한 뒤 승인'의 기대 문구를 결제 상태 검사의 문구(처리할 수 없는 결제)로 수정 [AI 초안]
 ***/
package com.cinema.backend.domain.payment;

import com.cinema.backend.TestcontainersConfiguration;
import com.cinema.backend.domain.member.Member;
import com.cinema.backend.domain.member.MemberRepository;
import com.cinema.backend.domain.member.MemberService;
import com.cinema.backend.domain.movie.MovieRepository;
import com.cinema.backend.domain.movie.MovieService;
import com.cinema.backend.domain.payment.gateway.FakePaymentGateway;
import com.cinema.backend.domain.payment.gateway.PgPaymentStatus;
import com.cinema.backend.domain.reservation.Reservation;
import com.cinema.backend.domain.reservation.ReservationCancelService;
import com.cinema.backend.domain.reservation.ReservationRepository;
import com.cinema.backend.domain.reservation.ReservationSeatRepository;
import com.cinema.backend.domain.reservation.ReservationService;
import com.cinema.backend.domain.reservation.dto.OnlineReservationResponse;
import com.cinema.backend.domain.reservation.dto.ReservationResponse;
import com.cinema.backend.domain.screen.ScreenRepository;
import com.cinema.backend.domain.screen.ScreenService;
import com.cinema.backend.domain.screen.SeatGradeRepository;
import com.cinema.backend.domain.screen.SeatGradeService;
import com.cinema.backend.domain.screen.SeatRepository;
import com.cinema.backend.domain.screen.SeatService;
import com.cinema.backend.domain.showtime.ShowtimeRepository;
import com.cinema.backend.domain.showtime.ShowtimeService;
import com.cinema.backend.global.exception.ConflictException;
import com.cinema.backend.global.exception.PaymentPendingException;
import com.cinema.backend.global.exception.PaymentProcessingException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// 서비스 안의 트랜잭션이 각각 커밋되는지 확인해야 하므로 @Transactional을 쓰지 않음 (ReservationConcurrencyTest와 같은 이유)
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class PaymentConfirmTest {

    @Autowired private ReservationService reservationService;
    @Autowired private ReservationCancelService reservationCancelService;
    @Autowired private PaymentConfirmService paymentConfirmService;
    @Autowired private FakePaymentGateway fakePaymentGateway;
    @Autowired private JdbcTemplate jdbcTemplate;

    @Autowired private MovieService movieService;
    @Autowired private ScreenService screenService;
    @Autowired private SeatGradeService seatGradeService;
    @Autowired private SeatService seatService;
    @Autowired private ShowtimeService showtimeService;
    @Autowired private MemberService memberService;

    @Autowired private PaymentRepository paymentRepository;
    @Autowired private ReservationRepository reservationRepository;
    @Autowired private ReservationSeatRepository reservationSeatRepository;
    @Autowired private ShowtimeRepository showtimeRepository;
    @Autowired private SeatRepository seatRepository;
    @Autowired private SeatGradeRepository seatGradeRepository;
    @Autowired private ScreenRepository screenRepository;
    @Autowired private MovieRepository movieRepository;
    @Autowired private MemberRepository memberRepository;

    private static final String MOVIE_NAME = "결제승인테스트 영화";

    private final List<Long> memberIds = new ArrayList<>();

    private String ownerEmail;
    private String otherEmail;
    private Long reservationId;
    private String orderId;
    private int amount;

    @BeforeEach
    void setUp() {

        fakePaymentGateway.reset();

        // 영화: 공개(ACTIVE) · 상영 중, 상영관: 생성 시 CLOSED이므로 ACTIVE로 변경 (ReservationOnlinePaymentTest와 같은 방식)
        Long movieId = movieService.createMovie(MOVIE_NAME, null, null, null, 120).getId();
        movieService.updateMovie(movieId, MOVIE_NAME, null, "SHOWING", "ACTIVE", null, null, 120);

        Long screenId = createActiveScreen("결제승인테스트관");

        Long gradeId = seatGradeService.createSeatGrade("결제승인테스트-일반", 10000, null).getId();
        Long seatId = seatService.createSeat(screenId, gradeId, "A", 1, null).getId();

        // 상영 일정: 2099년(D-37), 활성화
        Long showtimeId = showtimeService.createShowtime(movieId, screenId, at(1, 13, 0)).getId();
        showtimeService.updateShowtimeStatus(showtimeId, "ACTIVE");

        ownerEmail = "confirm-owner@test.com";
        memberIds.add(memberService.createMember(ownerEmail, "password1234", "결제승인테스트회원").getId());
        verifyEmail(ownerEmail);

        otherEmail = "confirm-other@test.com";
        memberIds.add(memberService.createMember(otherEmail, "password1234", "결제승인테스트다른회원").getId());
        verifyEmail(otherEmail);

        OnlineReservationResponse response =
                reservationService.createOnlineReservation(ownerEmail, showtimeId, List.of(seatId));
        reservationId = response.getId();
        orderId = response.getOrderId();
        amount = response.getTotalPrice();
    }

    @AfterEach
    void tearDown() {

        // 외래 키 순서대로 삭제(자식 → 부모), 회원은 이 테스트가 만든 회원만 삭제 (ReservationConcurrencyTest와 같은 방식)
        paymentRepository.deleteAllInBatch();
        reservationSeatRepository.deleteAllInBatch();
        reservationRepository.deleteAllInBatch();
        showtimeRepository.deleteAllInBatch();
        seatRepository.deleteAllInBatch();
        seatGradeRepository.deleteAllInBatch();
        screenRepository.deleteAllInBatch();
        movieRepository.deleteAllInBatch();
        memberRepository.deleteAllByIdInBatch(memberIds);
    }

    @Test
    @DisplayName("승인 성공 → 응답 CONFIRMED, 결제 DONE(가짜 PG가 준 승인 시각 · paymentKey 저장), 예약 CONFIRMED, " +
            "PG confirm 1회(요청값 · 주문 번호 · 금액 그대로 전달)")
    void confirm_approved_confirmsReservationAndCompletesPayment() {

        LocalDateTime expectedApprovedAt = fakePaymentGateway.getApprovedAt();

        ReservationResponse response =
                paymentConfirmService.confirm(ownerEmail, orderId, "payment-key-1", amount);

        assertThat(response.getReservationStatus()).isEqualTo(Reservation.ReservationStatus.CONFIRMED);

        Payment payment = paymentOf(orderId);
        assertThat(payment.getPaymentStatus()).isEqualTo(Payment.PaymentStatus.DONE);
        assertThat(payment.getApprovedAt()).isEqualTo(expectedApprovedAt);
        assertThat(payment.getPaymentKey()).isEqualTo("payment-key-1");

        Reservation reservation = reservationOf(reservationId);
        assertThat(reservation.getReservationStatus()).isEqualTo(Reservation.ReservationStatus.CONFIRMED);

        assertThat(fakePaymentGateway.getConfirmCallCount()).isEqualTo(1);
        assertThat(fakePaymentGateway.getLastConfirmPaymentKey()).isEqualTo("payment-key-1");
        assertThat(fakePaymentGateway.getLastConfirmOrderId()).isEqualTo(orderId);
        assertThat(fakePaymentGateway.getLastConfirmAmount()).isEqualTo(amount);
    }

    @Test
    @DisplayName("PG 거절(REJECTED) → IllegalArgumentException(결제가 승인되지 않았습니다 포함), 결제 FAILED(코드 · 메시지 저장), 예약 PENDING")
    void confirm_rejected_failsPaymentAndKeepsReservationPending() {

        fakePaymentGateway.setConfirmRejected("REJECT_CARD_COMPANY", "카드사에서 승인을 거절했습니다.");

        assertThatThrownBy(() -> paymentConfirmService.confirm(ownerEmail, orderId, "payment-key-2", amount))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("결제가 승인되지 않았습니다");

        Payment payment = paymentOf(orderId);
        assertThat(payment.getPaymentStatus()).isEqualTo(Payment.PaymentStatus.FAILED);
        assertThat(payment.getFailureCode()).isEqualTo("REJECT_CARD_COMPANY");
        assertThat(payment.getFailureMessage()).isEqualTo("카드사에서 승인을 거절했습니다.");

        Reservation reservation = reservationOf(reservationId);
        assertThat(reservation.getReservationStatus()).isEqualTo(Reservation.ReservationStatus.PENDING);
    }

    @Test
    @DisplayName("결과 불명(UNKNOWN) → PaymentPendingException, 결제 IN_PROGRESS(paymentKey 저장), 예약 PENDING, cancel 호출 없음")
    void confirm_unknown_keepsInProgressAndThrowsPending() {

        fakePaymentGateway.setConfirmUnknown("토스페이먼츠 승인 응답 없음", null);

        assertThatThrownBy(() -> paymentConfirmService.confirm(ownerEmail, orderId, "payment-key-3", amount))
                .isInstanceOf(PaymentPendingException.class);

        Payment payment = paymentOf(orderId);
        assertThat(payment.getPaymentStatus()).isEqualTo(Payment.PaymentStatus.IN_PROGRESS);
        assertThat(payment.getPaymentKey()).isEqualTo("payment-key-3");

        Reservation reservation = reservationOf(reservationId);
        assertThat(reservation.getReservationStatus()).isEqualTo(Reservation.ReservationStatus.PENDING);

        assertThat(fakePaymentGateway.getCancelCallCount()).isZero();
    }

    @Test
    @DisplayName("승인 응답인데 APPROVED가 아님 → PaymentPendingException, 결제 NEEDS_CHECK(실패 메시지에 그 상태 포함)")
    void confirm_approvedResponseNotApprovedStatus_marksNeedsCheck() {

        fakePaymentGateway.setConfirmNotApproved(PgPaymentStatus.NOT_APPROVED);

        assertThatThrownBy(() -> paymentConfirmService.confirm(ownerEmail, orderId, "payment-key-4", amount))
                .isInstanceOf(PaymentPendingException.class);

        Payment payment = paymentOf(orderId);
        assertThat(payment.getPaymentStatus()).isEqualTo(Payment.PaymentStatus.NEEDS_CHECK);
        assertThat(payment.getFailureMessage()).contains("NOT_APPROVED");
    }

    @Test
    @DisplayName("보상 취소 성공(승인 + approvedAt null로 트랜잭션 2 실패 유도) → PaymentProcessingException, " +
            "cancel 1회(paymentKey = 승인 요청의 결제 키, idempotencyKey = compensate-주문번호), " +
            "결제 FAILED(COMPENSATED), 예약 PENDING")
    void confirm_postApprovalFailureWithSuccessfulCompensation_failsPaymentAsCompensated() {

        fakePaymentGateway.setConfirmApprovedWithNullApprovedAt();

        assertThatThrownBy(() -> paymentConfirmService.confirm(ownerEmail, orderId, "payment-key-5", amount))
                .isInstanceOf(PaymentProcessingException.class);

        assertThat(fakePaymentGateway.getCancelCallCount()).isEqualTo(1);
        assertThat(fakePaymentGateway.getLastCancelPaymentKey()).isEqualTo("payment-key-5");
        assertThat(fakePaymentGateway.getLastCancelIdempotencyKey()).isEqualTo("compensate-" + orderId);

        Payment payment = paymentOf(orderId);
        assertThat(payment.getPaymentStatus()).isEqualTo(Payment.PaymentStatus.FAILED);
        assertThat(payment.getFailureCode()).isEqualTo("COMPENSATED");

        Reservation reservation = reservationOf(reservationId);
        assertThat(reservation.getReservationStatus()).isEqualTo(Reservation.ReservationStatus.PENDING);
    }

    @Test
    @DisplayName("보상 취소 실패(승인 + approvedAt null 유도 + 취소도 실패) → PaymentProcessingException, " +
            "결제 NEEDS_CHECK(실패 메시지가 '보상 취소 실패'로 시작)")
    void confirm_postApprovalFailureWithFailedCompensation_marksNeedsCheck() {

        fakePaymentGateway.setConfirmApprovedWithNullApprovedAt();
        fakePaymentGateway.setCancelFails("토스페이먼츠 취소 응답 없음");

        assertThatThrownBy(() -> paymentConfirmService.confirm(ownerEmail, orderId, "payment-key-6", amount))
                .isInstanceOf(PaymentProcessingException.class);

        Payment payment = paymentOf(orderId);
        assertThat(payment.getPaymentStatus()).isEqualTo(Payment.PaymentStatus.NEEDS_CHECK);
        assertThat(payment.getFailureMessage()).startsWith("보상 취소 실패");
    }

    @Test
    @DisplayName("금액 불일치 → IllegalArgumentException, 결제 READY 그대로(paymentKey null), PG confirm 호출 없음")
    void confirm_amountMismatch_rejectsWithoutCallingGateway() {

        assertThatThrownBy(() ->
                paymentConfirmService.confirm(ownerEmail, orderId, "payment-key-7", amount + 1))
                .isInstanceOf(IllegalArgumentException.class);

        Payment payment = paymentOf(orderId);
        assertThat(payment.getPaymentStatus()).isEqualTo(Payment.PaymentStatus.READY);
        assertThat(payment.getPaymentKey()).isNull();

        assertThat(fakePaymentGateway.getConfirmCallCount()).isZero();
    }

    @Test
    @DisplayName("다른 회원이 승인 요청 → AccessDeniedException, 결제 READY 그대로, PG confirm 호출 없음")
    void confirm_differentMember_rejectsWithoutCallingGateway() {

        assertThatThrownBy(() ->
                paymentConfirmService.confirm(otherEmail, orderId, "payment-key-8", amount))
                .isInstanceOf(AccessDeniedException.class);

        Payment payment = paymentOf(orderId);
        assertThat(payment.getPaymentStatus()).isEqualTo(Payment.PaymentStatus.READY);

        assertThat(fakePaymentGateway.getConfirmCallCount()).isZero();
    }

    @Test
    @DisplayName("존재하지 않는 주문 번호 → IllegalArgumentException")
    void confirm_unknownOrderId_rejected() {

        assertThatThrownBy(() ->
                paymentConfirmService.confirm(ownerEmail, "없는-주문번호", "payment-key-9", amount))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("존재하지 않는 주문입니다.");
    }

    @Test
    @DisplayName("승인 성공 후 같은 주문을 다시 승인 → ConflictException(이미 완료된 결제), PG confirm은 전체 1회")
    void confirm_afterAlreadyApproved_rejectsAsConflictWithoutRetryingGateway() {

        paymentConfirmService.confirm(ownerEmail, orderId, "payment-key-10a", amount);

        assertThatThrownBy(() ->
                paymentConfirmService.confirm(ownerEmail, orderId, "payment-key-10b", amount))
                .isInstanceOf(ConflictException.class)
                .hasMessage("이미 완료된 결제입니다.");

        assertThat(fakePaymentGateway.getConfirmCallCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("결과 불명(UNKNOWN) 후 다시 승인 → ConflictException(처리 중), PG confirm은 전체 1회")
    void confirm_afterUnknownResult_rejectsAsConflictWithoutRetryingGateway() {

        fakePaymentGateway.setConfirmUnknown("토스페이먼츠 승인 응답 없음", null);
        assertThatThrownBy(() ->
                paymentConfirmService.confirm(ownerEmail, orderId, "payment-key-11a", amount))
                .isInstanceOf(PaymentPendingException.class);

        assertThatThrownBy(() ->
                paymentConfirmService.confirm(ownerEmail, orderId, "payment-key-11b", amount))
                .isInstanceOf(ConflictException.class)
                .hasMessage("결제를 처리하고 있습니다. 잠시 후 예매 내역을 확인해 주세요.");

        assertThat(fakePaymentGateway.getConfirmCallCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("거절(REJECTED) 후 다시 승인 → ConflictException(처리할 수 없는 결제), PG confirm은 전체 1회")
    void confirm_afterRejected_rejectsAsConflictWithoutRetryingGateway() {

        fakePaymentGateway.setConfirmRejected("REJECT_CARD_COMPANY", "카드사에서 승인을 거절했습니다.");
        assertThatThrownBy(() ->
                paymentConfirmService.confirm(ownerEmail, orderId, "payment-key-12a", amount))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() ->
                paymentConfirmService.confirm(ownerEmail, orderId, "payment-key-12b", amount))
                .isInstanceOf(ConflictException.class)
                .hasMessage("처리할 수 없는 결제입니다.");

        assertThat(fakePaymentGateway.getConfirmCallCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("결제 기한이 지난 뒤 승인 → ConflictException(결제 기한), PG confirm 호출 없음")
    void confirm_afterPaymentDeadlinePassed_rejectsAsConflictWithoutCallingGateway() {

        // 개발자가 허용한 예외(D-37 규칙 2): expires_at만 JdbcTemplate으로 직접 과거로 수정
        jdbcTemplate.update(
                "UPDATE reservations SET expires_at = ? WHERE id = ?",
                LocalDateTime.now().minusMinutes(1),
                reservationId
        );

        assertThatThrownBy(() ->
                paymentConfirmService.confirm(ownerEmail, orderId, "payment-key-13", amount))
                .isInstanceOf(ConflictException.class)
                .hasMessage("결제 기한이 지났습니다. 다시 예매해 주세요.");

        assertThat(fakePaymentGateway.getConfirmCallCount()).isZero();
    }

    @Test
    @DisplayName("예약을 취소한 뒤 승인 → ConflictException(처리할 수 없는 결제), PG confirm 호출 없음")
    void confirm_afterReservationCanceled_rejectsAsConflictWithoutCallingGateway() {

        reservationCancelService.cancelMyReservation(ownerEmail, reservationId);

        assertThatThrownBy(() ->
                paymentConfirmService.confirm(ownerEmail, orderId, "payment-key-14", amount))
                .isInstanceOf(ConflictException.class)
                .hasMessage("처리할 수 없는 결제입니다.");

        assertThat(fakePaymentGateway.getConfirmCallCount()).isZero();
    }

    // findByOrderIdForUpdate() · findByIdForUpdate()는 비관적 락이라 트랜잭션 밖에서 호출하면
    // "No active transaction" 오류가 난다(테스트에는 락이 필요 없음). 결제 조회 전용 리포지토리 메서드를
    // 추가하지 않고, ReservationOnlinePaymentTest의 paymentsOf()와 같은 방식(findAll() 결과를 걸러 확인)을 쓴다.
    private Payment paymentOf(String orderId) {

        return paymentRepository.findAll().stream()
                .filter(payment -> payment.getOrderId().equals(orderId))
                .findFirst()
                .orElseThrow();
    }

    private Reservation reservationOf(Long reservationId) {

        return reservationRepository.findById(reservationId).orElseThrow();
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
