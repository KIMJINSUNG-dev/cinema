/***
 * ReservationCancelService의 예매 취소 · 환불 흐름(D-64 "7-5 예매 취소 시 환불 설계") 통합 테스트를 담당하는 클래스
 * [AI 초안] 7-5 예매 취소 · 환불 테스트 작성 (PaymentConfirmTest.java 구조 참고)
 * - 클래스에 @Transactional을 붙이지 않는다: 트랜잭션 1(prepareMyCancel · prepareStaffCancel)이 커밋한
 *   CANCEL_REQUESTED가 PG 호출이나 트랜잭션 2(completeCancel)의 실패 뒤에도 DB에 남는지 확인해야 하기 때문이다.
 *   @Transactional이 있으면 모든 단계가 테스트 트랜잭션 하나에 합쳐져 이 동작을 확인할 수 없다.
 * - 정리는 PaymentConfirmTest와 같은 방식(@AfterEach에서 외래 키 역순 deleteAllInBatch, 회원은 이 테스트가 만든 회원만)으로 한다.
 * - 결제 · 예약 상태는 SQL이 아니라 실제 서비스 흐름으로 만든다
 *   (결제 완료 = 온라인 예약 + PaymentConfirmService.confirm()의 가짜 PG 승인).
 * - 11번(PG 취소 성공 후 트랜잭션 2 실패): 가짜 PG의 cancel() 처리 중에 커넥션 풀의 연결을 모두 빌려 두어,
 *   뒤이은 트랜잭션 2가 DB 연결을 얻지 못하게 한다(PG 취소 직후 DB 장애가 난 상황).
 *   상태를 직접 바꾸지 않으므로 실패 뒤에 남는 상태가 운영 코드가 만든 그대로다.
 *   연결 대기 시간은 이 테스트 동안만 줄이고, 빌린 연결과 함께 finally에서 되돌린다(풀은 다른 테스트와 공유).
 * - 14번(취소 마감): 상영 시작을 지금 + 10분으로 만들어 마감(상영 시작 - 15분)이 이미 지난 상태로 둔다
 *   (ReservationLookupCancelTest의 마감 테스트와 같은 방식).
 * - 15번(환불 재시도는 마감 뒤에도 허용): 첫 취소는 마감 전, 재시도는 마감 후여야 하는데 서비스로는 예약이 있는
 *   상영 일정의 시각을 바꿀 수 없으므로(D-44), 개발자가 허용한 예외로 상영 시작 시각만 JdbcTemplate으로 수정한다
 *   (D-37 규칙 2 예외, 결제 · 예약 상태는 서비스 흐름으로 만듦).
 *   이 클래스는 @Transactional이 없어 서비스 · 리포지토리 호출마다 영속성 컨텍스트가 새로 만들어지므로,
 *   직접 수정한 값이 1차 캐시에 가려지지 않는다(entityManager.clear() 불필요). 수정 뒤 다시 조회해 이를 확인한다.
 * 작성이력
 * -2027-01-02: 파일 생성 및 작성
 * -2027-01-02: 리뷰 반영 — 15번(환불 결과 불명 뒤 취소 마감이 지나도 재시도로 마무리) 추가
 ***/
package com.cinema.backend.domain.reservation;

import com.cinema.backend.TestcontainersConfiguration;
import com.cinema.backend.domain.member.Member;
import com.cinema.backend.domain.member.MemberRepository;
import com.cinema.backend.domain.member.MemberService;
import com.cinema.backend.domain.movie.MovieRepository;
import com.cinema.backend.domain.movie.MovieService;
import com.cinema.backend.domain.payment.Payment;
import com.cinema.backend.domain.payment.PaymentConfirmService;
import com.cinema.backend.domain.payment.PaymentRepository;
import com.cinema.backend.domain.payment.gateway.FakePaymentGateway;
import com.cinema.backend.domain.payment.gateway.PgPaymentStatus;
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
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.CannotCreateTransactionException;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLTransientConnectionException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// 트랜잭션 1의 커밋이 실패 뒤에도 남는지 확인해야 하므로 @Transactional을 쓰지 않음 (파일 머리 주석 참고)
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class ReservationCancelTest {

    @Autowired private ReservationCancelService reservationCancelService;
    @Autowired private ReservationService reservationService;
    @Autowired private PaymentConfirmService paymentConfirmService;
    @Autowired private FakePaymentGateway fakePaymentGateway;
    @Autowired private DataSource dataSource;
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

    private static final String MOVIE_NAME = "예매취소테스트 영화";
    private static final String PAYMENT_KEY = "cancel-test-payment-key";

    private static final String REFUND_FAILED_MESSAGE = "환불 처리 중 문제가 발생했습니다. 고객센터로 문의해 주세요.";
    private static final String NEEDS_CHECK_MESSAGE = "결제 확인이 필요한 예약입니다. 고객센터로 문의해 주세요.";

    private final List<Long> memberIds = new ArrayList<>();

    private Long movieId;
    private Long screenId;
    private Long seatId;
    private Long showtimeId; // 활성화된 상영 일정 (2099-01-01 13:00)
    private String ownerEmail;
    private Long ownerMemberId;
    private String otherEmail;
    private String staffEmail;

    @BeforeEach
    void setUp() {

        fakePaymentGateway.reset();

        // 영화: 공개(ACTIVE) · 상영 중, 상영관: 생성 시 CLOSED이므로 ACTIVE로 변경 (PaymentConfirmTest와 같은 방식)
        movieId = movieService.createMovie(MOVIE_NAME, null, null, null, 120).getId();
        movieService.updateMovie(movieId, MOVIE_NAME, null, "SHOWING", "ACTIVE", null, null, 120);

        screenId = createActiveScreen("예매취소테스트관");

        Long gradeId = seatGradeService.createSeatGrade("예매취소테스트-일반", 10000, null).getId();
        seatId = seatService.createSeat(screenId, gradeId, "A", 1, null).getId();

        // 상영 일정: 2099년(D-37), 활성화
        showtimeId = createActiveShowtime(at(1, 13, 0));

        ownerEmail = "cancel-owner@test.com";
        ownerMemberId = memberService.createMember(ownerEmail, "password1234", "예매취소테스트회원").getId();
        memberIds.add(ownerMemberId);
        verifyEmail(ownerEmail);

        otherEmail = "cancel-other@test.com";
        memberIds.add(memberService.createMember(otherEmail, "password1234", "예매취소테스트다른회원").getId());
        verifyEmail(otherEmail);

        // 매표소 예약 처리 직원 (ReservationBoxOfficeTest와 같은 준비 방식)
        staffEmail = "cancel-staff@test.com";
        Long staffId = memberService.createMember(staffEmail, "password1234", "예매취소테스트직원").getId();
        memberIds.add(staffId);
        memberService.updateMember(staffId, "예매취소테스트직원", "STAFF", false);
    }

    @AfterEach
    void tearDown() {

        // 외래 키 순서대로 삭제(자식 → 부모), 회원은 이 테스트가 만든 회원만 삭제 (PaymentConfirmTest와 같은 방식)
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

    // ---------- PG 없는 취소 ----------

    @Test
    @DisplayName("결제 전(PENDING · READY) 예약 취소 → 예약 CANCELED, 결제 FAILED(CANCELED), PG cancel 호출 없음")
    void cancel_pendingWithReadyPayment_cancelsAndFailsPaymentWithoutGateway() {

        OnlineReservationResponse reserved = reserveOnline(showtimeId);

        ReservationResponse response = reservationCancelService.cancelMyReservation(ownerEmail, reserved.getId());

        assertThat(response.getReservationStatus()).isEqualTo(Reservation.ReservationStatus.CANCELED);
        assertReservationStatus(reserved.getId(), Reservation.ReservationStatus.CANCELED);

        Payment payment = paymentOf(reserved.getOrderId());
        assertThat(payment.getPaymentStatus()).isEqualTo(Payment.PaymentStatus.FAILED);
        assertThat(payment.getFailureCode()).isEqualTo("CANCELED");
        assertThat(payment.getFailureMessage()).isEqualTo("결제 전 예약 취소");

        assertThat(fakePaymentGateway.getCancelCallCount()).isZero();
    }

    @Test
    @DisplayName("승인이 거절된(결제 FAILED) PENDING 예약 취소 → 예약 CANCELED, 결제는 FAILED · 거절 코드 그대로, PG cancel 호출 없음")
    void cancel_pendingWithRejectedPayment_cancelsAndKeepsFailureCode() {

        OnlineReservationResponse reserved = reserveOnline(showtimeId);
        fakePaymentGateway.setConfirmRejected("REJECT_CARD_COMPANY", "카드사에서 승인을 거절했습니다.");
        assertThatThrownBy(() -> confirm(reserved)).isInstanceOf(IllegalArgumentException.class);

        ReservationResponse response = reservationCancelService.cancelMyReservation(ownerEmail, reserved.getId());

        assertThat(response.getReservationStatus()).isEqualTo(Reservation.ReservationStatus.CANCELED);
        assertReservationStatus(reserved.getId(), Reservation.ReservationStatus.CANCELED);

        Payment payment = paymentOf(reserved.getOrderId());
        assertThat(payment.getPaymentStatus()).isEqualTo(Payment.PaymentStatus.FAILED);
        assertThat(payment.getFailureCode()).isEqualTo("REJECT_CARD_COMPANY");
        assertThat(payment.getFailureMessage()).isEqualTo("카드사에서 승인을 거절했습니다.");

        assertThat(fakePaymentGateway.getCancelCallCount()).isZero();
    }

    @Test
    @DisplayName("결제가 없는 매표소 예약을 직원이 취소 → 예약 CANCELED, PG cancel 호출 없음")
    void cancel_boxOfficeReservationByStaff_cancelsWithoutGateway() {

        Long reservationId = reservationService.createBoxOfficeMemberReservation(
                staffEmail, ownerMemberId, showtimeId, List.of(seatId)).getId();

        ReservationResponse response = reservationCancelService.cancelReservation(reservationId);

        assertThat(response.getReservationStatus()).isEqualTo(Reservation.ReservationStatus.CANCELED);
        assertReservationStatus(reservationId, Reservation.ReservationStatus.CANCELED);

        assertThat(fakePaymentGateway.getCancelCallCount()).isZero();
    }

    @Test
    @DisplayName("승인 결과 불명(결제 IN_PROGRESS)인 예약 취소 → ConflictException(처리 중), 예약 PENDING · 결제 IN_PROGRESS 그대로, PG cancel 호출 없음")
    void cancel_inProgressPayment_rejectsAsConflict() {

        OnlineReservationResponse reserved = reserveOnline(showtimeId);
        fakePaymentGateway.setConfirmUnknown("토스페이먼츠 승인 응답 없음", null);
        assertThatThrownBy(() -> confirm(reserved)).isInstanceOf(PaymentPendingException.class);

        assertThatThrownBy(() -> reservationCancelService.cancelMyReservation(ownerEmail, reserved.getId()))
                .isInstanceOf(ConflictException.class)
                .hasMessage("결제를 처리하고 있습니다. 잠시 후 예매 내역을 확인해 주세요.");

        assertReservationStatus(reserved.getId(), Reservation.ReservationStatus.PENDING);
        assertPaymentStatus(reserved.getOrderId(), Payment.PaymentStatus.IN_PROGRESS);

        assertThat(fakePaymentGateway.getCancelCallCount()).isZero();
    }

    @Test
    @DisplayName("승인 응답 상태 이상(결제 NEEDS_CHECK)인 예약 취소 → ConflictException(확인 필요), 예약 PENDING · 결제 NEEDS_CHECK 그대로, PG cancel 호출 없음")
    void cancel_needsCheckPayment_rejectsAsConflict() {

        OnlineReservationResponse reserved = reserveOnline(showtimeId);
        fakePaymentGateway.setConfirmNotApproved(PgPaymentStatus.NOT_APPROVED);
        assertThatThrownBy(() -> confirm(reserved)).isInstanceOf(PaymentPendingException.class);

        assertThatThrownBy(() -> reservationCancelService.cancelMyReservation(ownerEmail, reserved.getId()))
                .isInstanceOf(ConflictException.class)
                .hasMessage(NEEDS_CHECK_MESSAGE);

        assertReservationStatus(reserved.getId(), Reservation.ReservationStatus.PENDING);
        assertPaymentStatus(reserved.getOrderId(), Payment.PaymentStatus.NEEDS_CHECK);

        assertThat(fakePaymentGateway.getCancelCallCount()).isZero();
    }

    // ---------- 환불 ----------

    @Test
    @DisplayName("결제 완료 예약을 고객이 취소 → 예약 CANCELED, 결제 CANCELED(취소 시각 기록), " +
            "PG cancel 1회(승인 때의 결제 키 · 멱등 키 cancel-주문번호 · 사유 '고객 요청 취소')")
    void cancel_paidReservationByCustomer_refundsAndCancels() {

        OnlineReservationResponse paid = reserveAndPay(showtimeId);

        ReservationResponse response = reservationCancelService.cancelMyReservation(ownerEmail, paid.getId());

        assertRefunded(response, paid);
        assertThat(fakePaymentGateway.getLastCancelReason()).isEqualTo("고객 요청 취소");
    }

    @Test
    @DisplayName("결제 완료 예약을 직원이 취소 → 예약 CANCELED, 결제 CANCELED(취소 시각 기록), " +
            "PG cancel 1회(승인 때의 결제 키 · 멱등 키 cancel-주문번호 · 사유 '매표소 취소')")
    void cancel_paidReservationByStaff_refundsAndCancels() {

        OnlineReservationResponse paid = reserveAndPay(showtimeId);

        ReservationResponse response = reservationCancelService.cancelReservation(paid.getId());

        assertRefunded(response, paid);
        assertThat(fakePaymentGateway.getLastCancelReason()).isEqualTo("매표소 취소");
    }

    @Test
    @DisplayName("환불 PG 거절 → PaymentProcessingException, 결제 NEEDS_CHECK(실패 메시지에 PG 코드), 예약 CONFIRMED. " +
            "다시 취소하면 ConflictException(확인 필요)이고 PG cancel은 전체 1회")
    void cancel_refundRejected_marksNeedsCheckAndBlocksRetry() {

        OnlineReservationResponse paid = reserveAndPay(showtimeId);
        fakePaymentGateway.setCancelRejected("NOT_CANCELABLE_PAYMENT", "취소할 수 없는 결제입니다.");

        assertThatThrownBy(() -> reservationCancelService.cancelMyReservation(ownerEmail, paid.getId()))
                .isInstanceOf(PaymentProcessingException.class)
                .hasMessage(REFUND_FAILED_MESSAGE);

        Payment payment = paymentOf(paid.getOrderId());
        assertThat(payment.getPaymentStatus()).isEqualTo(Payment.PaymentStatus.NEEDS_CHECK);
        assertThat(payment.getFailureMessage()).contains("NOT_CANCELABLE_PAYMENT");
        assertReservationStatus(paid.getId(), Reservation.ReservationStatus.CONFIRMED);
        assertThat(fakePaymentGateway.getCancelCallCount()).isEqualTo(1);

        assertThatThrownBy(() -> reservationCancelService.cancelMyReservation(ownerEmail, paid.getId()))
                .isInstanceOf(ConflictException.class)
                .hasMessage(NEEDS_CHECK_MESSAGE);

        assertPaymentStatus(paid.getOrderId(), Payment.PaymentStatus.NEEDS_CHECK);
        assertReservationStatus(paid.getId(), Reservation.ReservationStatus.CONFIRMED);
        assertThat(fakePaymentGateway.getCancelCallCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("환불 결과 불명 → PaymentPendingException, 결제 CANCEL_REQUESTED · 예약 CONFIRMED. " +
            "PG가 정상이 된 뒤 다시 취소하면 예약 · 결제 CANCELED, PG cancel은 전체 2회이고 두 번 모두 같은 멱등 키")
    void cancel_refundUnknown_keepsCancelRequestedAndRetrySucceedsWithSameKey() {

        OnlineReservationResponse paid = reserveAndPay(showtimeId);
        fakePaymentGateway.setCancelFails("토스페이먼츠 취소 응답 없음");

        assertThatThrownBy(() -> reservationCancelService.cancelMyReservation(ownerEmail, paid.getId()))
                .isInstanceOf(PaymentPendingException.class)
                .hasMessage("환불 결과를 확인하고 있습니다. 잠시 후 다시 시도해 주세요.");

        assertPaymentStatus(paid.getOrderId(), Payment.PaymentStatus.CANCEL_REQUESTED);
        assertReservationStatus(paid.getId(), Reservation.ReservationStatus.CONFIRMED);
        assertThat(fakePaymentGateway.getCancelCallCount()).isEqualTo(1);
        assertThat(fakePaymentGateway.getLastCancelIdempotencyKey()).isEqualTo("cancel-" + paid.getOrderId());

        fakePaymentGateway.setCancelSucceeds();

        ReservationResponse response = reservationCancelService.cancelMyReservation(ownerEmail, paid.getId());

        assertThat(response.getReservationStatus()).isEqualTo(Reservation.ReservationStatus.CANCELED);
        assertPaymentStatus(paid.getOrderId(), Payment.PaymentStatus.CANCELED);
        assertReservationStatus(paid.getId(), Reservation.ReservationStatus.CANCELED);
        assertThat(fakePaymentGateway.getCancelCallCount()).isEqualTo(2);
        assertThat(fakePaymentGateway.getLastCancelIdempotencyKey()).isEqualTo("cancel-" + paid.getOrderId());
    }

    @Test
    @DisplayName("환불 응답 상태가 CANCELED가 아님 → PaymentProcessingException, 결제 NEEDS_CHECK(실패 메시지에 그 상태), 예약 CONFIRMED, PG cancel 1회")
    void cancel_refundResponseNotCanceled_marksNeedsCheck() {

        OnlineReservationResponse paid = reserveAndPay(showtimeId);
        fakePaymentGateway.setCancelNotCanceled(PgPaymentStatus.APPROVED);

        assertThatThrownBy(() -> reservationCancelService.cancelMyReservation(ownerEmail, paid.getId()))
                .isInstanceOf(PaymentProcessingException.class)
                .hasMessage(REFUND_FAILED_MESSAGE);

        Payment payment = paymentOf(paid.getOrderId());
        assertThat(payment.getPaymentStatus()).isEqualTo(Payment.PaymentStatus.NEEDS_CHECK);
        assertThat(payment.getFailureMessage()).contains("APPROVED");
        assertReservationStatus(paid.getId(), Reservation.ReservationStatus.CONFIRMED);

        assertThat(fakePaymentGateway.getCancelCallCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("PG 취소는 성공했는데 DB 연결 실패로 반영하지 못함 → PaymentProcessingException, 결제 CANCEL_REQUESTED · 예약 CONFIRMED. " +
            "DB가 정상이 된 뒤 다시 취소하면 예약 · 결제 CANCELED, PG cancel은 전체 2회이고 두 번 모두 같은 멱등 키")
    void cancel_completeCancelFails_keepsCancelRequestedAndRetrySucceeds() throws SQLException {

        OnlineReservationResponse paid = reserveAndPay(showtimeId);

        HikariDataSource pool = dataSource.unwrap(HikariDataSource.class);
        long originalTimeout = pool.getConnectionTimeout();
        List<Connection> borrowed = new ArrayList<>();

        try {

            fakePaymentGateway.setOnCancel(() -> {

                pool.setConnectionTimeout(500);
                borrowAllConnections(pool, borrowed);
            });

            // 원인까지 확인해, 의도한 위치(트랜잭션 2 시작)에서 실패했음을 보장한다
            assertThatThrownBy(() -> reservationCancelService.cancelMyReservation(ownerEmail, paid.getId()))
                    .isInstanceOf(PaymentProcessingException.class)
                    .hasMessage("취소 처리 중 오류가 발생했습니다. 잠시 후 다시 시도해 주세요.")
                    .hasCauseInstanceOf(CannotCreateTransactionException.class);
        } finally {

            fakePaymentGateway.setOnCancel(null);
            pool.setConnectionTimeout(originalTimeout);

            for (Connection connection : borrowed) {

                connection.close();
            }
        }

        assertPaymentStatus(paid.getOrderId(), Payment.PaymentStatus.CANCEL_REQUESTED);
        assertReservationStatus(paid.getId(), Reservation.ReservationStatus.CONFIRMED);
        assertThat(fakePaymentGateway.getCancelCallCount()).isEqualTo(1);
        assertThat(fakePaymentGateway.getLastCancelIdempotencyKey()).isEqualTo("cancel-" + paid.getOrderId());

        ReservationResponse response = reservationCancelService.cancelMyReservation(ownerEmail, paid.getId());

        assertThat(response.getReservationStatus()).isEqualTo(Reservation.ReservationStatus.CANCELED);
        assertPaymentStatus(paid.getOrderId(), Payment.PaymentStatus.CANCELED);
        assertReservationStatus(paid.getId(), Reservation.ReservationStatus.CANCELED);
        assertThat(fakePaymentGateway.getCancelCallCount()).isEqualTo(2);
        assertThat(fakePaymentGateway.getLastCancelIdempotencyKey()).isEqualTo("cancel-" + paid.getOrderId());
    }

    @Test
    @DisplayName("환불이 끝난 좌석을 다른 회원이 예약 → 성공(PENDING), PG cancel 1회")
    void cancel_refundedSeat_canBeReservedByOtherMember() {

        OnlineReservationResponse paid = reserveAndPay(showtimeId);
        reservationCancelService.cancelMyReservation(ownerEmail, paid.getId());

        OnlineReservationResponse rebooked =
                reservationService.createOnlineReservation(otherEmail, showtimeId, List.of(seatId));

        assertThat(rebooked.getId()).isNotEqualTo(paid.getId());
        assertReservationStatus(rebooked.getId(), Reservation.ReservationStatus.PENDING);
        assertReservationStatus(paid.getId(), Reservation.ReservationStatus.CANCELED);

        assertThat(fakePaymentGateway.getCancelCallCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("환불 완료 뒤 completeCancel을 한 번 더 호출 → 예외 없이 CANCELED 반환, 결제 CANCELED · 취소 시각 그대로, PG cancel 1회")
    void completeCancel_afterRefundCompleted_returnsCanceledWithoutChange() {

        OnlineReservationResponse paid = reserveAndPay(showtimeId);
        reservationCancelService.cancelMyReservation(ownerEmail, paid.getId());
        LocalDateTime firstCanceledAt = paymentOf(paid.getOrderId()).getCanceledAt();

        ReservationResponse response = reservationService.completeCancel(paid.getId());

        assertThat(response.getReservationStatus()).isEqualTo(Reservation.ReservationStatus.CANCELED);
        assertReservationStatus(paid.getId(), Reservation.ReservationStatus.CANCELED);

        Payment payment = paymentOf(paid.getOrderId());
        assertThat(payment.getPaymentStatus()).isEqualTo(Payment.PaymentStatus.CANCELED);
        assertThat(payment.getCanceledAt()).isEqualTo(firstCanceledAt);

        assertThat(fakePaymentGateway.getCancelCallCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("취소 마감이 지난 결제 완료 예약 취소 → ConflictException(취소 가능 시간), 예약 CONFIRMED · 결제 DONE 그대로, PG cancel 호출 없음")
    void cancel_paidReservationAfterDeadline_rejectsWithoutRefund() {

        Long soonShowtimeId = createActiveShowtime(LocalDateTime.now().plusMinutes(10));
        OnlineReservationResponse paid = reserveAndPay(soonShowtimeId);

        assertThatThrownBy(() -> reservationCancelService.cancelMyReservation(ownerEmail, paid.getId()))
                .isInstanceOf(ConflictException.class)
                .hasMessage("취소 가능 시간이 지난 예약입니다.");

        assertReservationStatus(paid.getId(), Reservation.ReservationStatus.CONFIRMED);
        assertPaymentStatus(paid.getOrderId(), Payment.PaymentStatus.DONE);

        assertThat(fakePaymentGateway.getCancelCallCount()).isZero();
    }

    @Test
    @DisplayName("환불 결과 불명(결제 CANCEL_REQUESTED) 뒤 취소 마감이 지남 → 다시 취소하면 마감과 관계없이 예약 · 결제 CANCELED, " +
            "PG cancel은 전체 2회이고 두 번 모두 같은 멱등 키")
    void cancel_retryAfterDeadlineWithCancelRequested_completesRefund() {

        OnlineReservationResponse paid = reserveAndPay(showtimeId);
        fakePaymentGateway.setCancelFails("토스페이먼츠 취소 응답 없음");

        assertThatThrownBy(() -> reservationCancelService.cancelMyReservation(ownerEmail, paid.getId()))
                .isInstanceOf(PaymentPendingException.class)
                .hasMessage("환불 결과를 확인하고 있습니다. 잠시 후 다시 시도해 주세요.");

        assertPaymentStatus(paid.getOrderId(), Payment.PaymentStatus.CANCEL_REQUESTED);
        assertReservationStatus(paid.getId(), Reservation.ReservationStatus.CONFIRMED);
        assertThat(fakePaymentGateway.getCancelCallCount()).isEqualTo(1);
        assertThat(fakePaymentGateway.getLastCancelIdempotencyKey()).isEqualTo("cancel-" + paid.getOrderId());

        // 개발자가 허용한 예외(D-37 규칙 2): start_time만 JdbcTemplate으로 직접 수정 (마감 = 상영 시작 - 15분, 이미 5분 지남)
        // 초 단위로 맞춰 DB 저장 과정의 소수점 이하 반올림이 비교에 영향을 주지 않게 한다
        LocalDateTime soonStartTime = LocalDateTime.now().plusMinutes(10).withNano(0);
        int updatedRows = jdbcTemplate.update(
                "UPDATE showtimes SET start_time = ? WHERE id = ?", soonStartTime, showtimeId);

        // JPA로 다시 조회해도 수정한 값이 보이는지 확인 (영속성 컨텍스트에 옛 값이 남아 있지 않음)
        assertThat(updatedRows).isEqualTo(1);
        assertThat(showtimeRepository.findById(showtimeId).orElseThrow().getStartTime()).isEqualTo(soonStartTime);

        fakePaymentGateway.setCancelSucceeds();

        ReservationResponse response = reservationCancelService.cancelMyReservation(ownerEmail, paid.getId());

        assertThat(response.getReservationStatus()).isEqualTo(Reservation.ReservationStatus.CANCELED);
        assertPaymentStatus(paid.getOrderId(), Payment.PaymentStatus.CANCELED);
        assertReservationStatus(paid.getId(), Reservation.ReservationStatus.CANCELED);
        assertThat(fakePaymentGateway.getCancelCallCount()).isEqualTo(2);
        assertThat(fakePaymentGateway.getLastCancelIdempotencyKey()).isEqualTo("cancel-" + paid.getOrderId());
    }

    private OnlineReservationResponse reserveOnline(Long showtimeId) {

        return reservationService.createOnlineReservation(ownerEmail, showtimeId, List.of(seatId));
    }

    private ReservationResponse confirm(OnlineReservationResponse reserved) {

        return paymentConfirmService.confirm(
                ownerEmail, reserved.getOrderId(), PAYMENT_KEY, reserved.getTotalPrice());
    }

    // 결제 완료 예약 준비: 온라인 예약 → 가짜 PG 승인 (시작 상태가 CONFIRMED · DONE인지도 확인)
    private OnlineReservationResponse reserveAndPay(Long showtimeId) {

        OnlineReservationResponse reserved = reserveOnline(showtimeId);
        confirm(reserved);

        assertReservationStatus(reserved.getId(), Reservation.ReservationStatus.CONFIRMED);
        assertPaymentStatus(reserved.getOrderId(), Payment.PaymentStatus.DONE);
        return reserved;
    }

    // 고객 · 직원 환불 성공의 공통 결과 확인 (환불 사유만 각 테스트에서 따로 확인)
    private void assertRefunded(ReservationResponse response, OnlineReservationResponse paid) {

        assertThat(response.getReservationStatus()).isEqualTo(Reservation.ReservationStatus.CANCELED);
        assertReservationStatus(paid.getId(), Reservation.ReservationStatus.CANCELED);

        Payment payment = paymentOf(paid.getOrderId());
        assertThat(payment.getPaymentStatus()).isEqualTo(Payment.PaymentStatus.CANCELED);
        assertThat(payment.getCanceledAt()).isNotNull();

        assertThat(fakePaymentGateway.getCancelCallCount()).isEqualTo(1);
        assertThat(fakePaymentGateway.getLastCancelPaymentKey()).isEqualTo(PAYMENT_KEY);
        assertThat(fakePaymentGateway.getLastCancelIdempotencyKey()).isEqualTo("cancel-" + paid.getOrderId());
    }

    private void assertReservationStatus(Long reservationId, Reservation.ReservationStatus expected) {

        assertThat(reservationRepository.findById(reservationId).orElseThrow().getReservationStatus())
                .isEqualTo(expected);
    }

    private void assertPaymentStatus(String orderId, Payment.PaymentStatus expected) {

        assertThat(paymentOf(orderId).getPaymentStatus()).isEqualTo(expected);
    }

    // 결제 조회 전용 리포지토리 메서드를 추가하지 않고 findAll() 결과를 걸러 확인 (PaymentConfirmTest와 같은 방식)
    private Payment paymentOf(String orderId) {

        return paymentRepository.findAll().stream()
                .filter(payment -> payment.getOrderId().equals(orderId))
                .findFirst()
                .orElseThrow();
    }

    // 풀이 더 이상 연결을 주지 못할 때까지 빌림 (풀 크기 설정값에 의존하지 않기 위해 개수를 세지 않음)
    private void borrowAllConnections(HikariDataSource pool, List<Connection> borrowed) {

        try {

            while (true) {

                borrowed.add(pool.getConnection());
            }
        } catch (SQLTransientConnectionException e) {

            // 연결 대기 시간 초과 = 풀 고갈, 의도한 상태이므로 정상 종료
        } catch (SQLException e) {

            throw new IllegalStateException("커넥션 풀 고갈 준비 중 예상하지 못한 오류가 발생했습니다.", e);
        }
    }

    // 테스트용 상영관 생성: 생성 시 CLOSED이므로 ACTIVE로 변경 (PaymentConfirmTest와 같은 방식)
    private Long createActiveScreen(String name) {

        Long id = screenService.createScreen(name).getId();
        screenService.updateScreen(id, name, "ACTIVE");
        return id;
    }

    private Long createActiveShowtime(LocalDateTime startTime) {

        Long id = showtimeService.createShowtime(movieId, screenId, startTime).getId();
        showtimeService.updateShowtimeStatus(id, "ACTIVE");
        return id;
    }

    // 생성 직후 이메일 인증 완료 상태로 변경 (온라인 예매 · 본인 취소의 이메일 인증 검사, D-61 보완)
    private void verifyEmail(String email) {

        Member member = memberRepository.findByEmail(email);
        member.updateEmailVerified(true);
        memberRepository.save(member);
    }

    // 2099년 기준 시각 (엔티티가 과거 시각을 거부하므로 먼 미래 날짜 사용, PaymentConfirmTest와 같은 방식)
    private LocalDateTime at(int day, int hour, int minute) {

        return LocalDateTime.of(2099, 1, day, hour, minute);
    }
}
