/***
 * Payment.java의 생성 규칙(ready())과 환불 관련 상태 전이를 검증하는 단위 테스트(Spring · DB 없이 실행)를 담당하는 클래스
 * [AI 초안] 7-1 결제 엔티티 · 예약 결제 기한 테스트 작성
 * (ReservationTest.java와 같이 Reservation은 필드를 읽지 않아 mock()으로 대체함)
 * 작성이력
 * -2026-12-23: 파일 생성 및 작성
 * -2027-01-02: 7-5 환불 상태 전이(requestCancel() · cancel() · markNeedsCheck()) 테스트 추가 [AI 초안]
 *              (상태는 필드를 바꾸지 않고 엔티티 메서드를 차례로 호출해 만듦, D-37 규칙 9)
 ***/
package com.cinema.backend.domain.payment;

import com.cinema.backend.domain.reservation.Reservation;
import com.cinema.backend.global.exception.ConflictException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class PaymentTest {

    private static final int AMOUNT = 10000;
    private static final LocalDateTime APPROVED_AT = LocalDateTime.of(2099, 1, 1, 10, 0);
    private static final LocalDateTime CANCELED_AT = LocalDateTime.of(2099, 1, 1, 11, 0);

    @Test
    @DisplayName("ready - 성공하면 상태는 READY, PG · 금액이 그대로 저장되고 주문번호는 UUID 형식(36자)이다")
    void ready_success_savesProviderAndAmountWithReadyStatusAndUuidOrderId() {

        Payment payment = Payment.ready(mock(Reservation.class), Payment.Provider.TOSS, AMOUNT);

        assertThat(payment.getPaymentStatus()).isEqualTo(Payment.PaymentStatus.READY);
        assertThat(payment.getProvider()).isEqualTo(Payment.Provider.TOSS);
        assertThat(payment.getAmount()).isEqualTo(AMOUNT);
        assertThat(payment.getOrderId()).hasSize(36);
        assertThat(payment.getOrderId())
                .matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    }

    @Test
    @DisplayName("ready - 두 번 호출하면 주문번호가 서로 다르다")
    void ready_calledTwice_generatesDifferentOrderIds() {

        Reservation reservation = mock(Reservation.class);

        Payment payment1 = Payment.ready(reservation, Payment.Provider.TOSS, AMOUNT);
        Payment payment2 = Payment.ready(reservation, Payment.Provider.TOSS, AMOUNT);

        assertThat(payment1.getOrderId()).isNotEqualTo(payment2.getOrderId());
    }

    @Test
    @DisplayName("ready - 예약정보가 없으면(null) 거부")
    void ready_nullReservation_rejected() {

        assertThatThrownBy(() -> Payment.ready(null, Payment.Provider.TOSS, AMOUNT))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("예약정보는 비워둘 수 없습니다.");
    }

    @Test
    @DisplayName("ready - PG정보가 없으면(null) 거부")
    void ready_nullProvider_rejected() {

        Reservation reservation = mock(Reservation.class);

        assertThatThrownBy(() -> Payment.ready(reservation, null, AMOUNT))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("PG정보는 비워둘 수 없습니다.");
    }

    @Test
    @DisplayName("ready - 금액이 0이면 거부")
    void ready_zeroAmount_rejected() {

        Reservation reservation = mock(Reservation.class);

        assertThatThrownBy(() -> Payment.ready(reservation, Payment.Provider.TOSS, 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("결제 금액은 1원 이상이어야 합니다.");
    }

    @Test
    @DisplayName("ready - 금액이 음수면 거부")
    void ready_negativeAmount_rejected() {

        Reservation reservation = mock(Reservation.class);

        assertThatThrownBy(() -> Payment.ready(reservation, Payment.Provider.TOSS, -1000))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("결제 금액은 1원 이상이어야 합니다.");
    }

    @Test
    @DisplayName("requestCancel - DONE이면 CANCEL_REQUESTED가 된다")
    void requestCancel_done_changesToCancelRequested() {

        Payment payment = donePayment();

        payment.requestCancel();

        assertThat(payment.getPaymentStatus()).isEqualTo(Payment.PaymentStatus.CANCEL_REQUESTED);
    }

    @Test
    @DisplayName("requestCancel - 이미 CANCEL_REQUESTED면 예외 없이 그대로다 (환불 재시도 허용)")
    void requestCancel_alreadyRequested_staysCancelRequested() {

        Payment payment = cancelRequestedPayment();

        payment.requestCancel();

        assertThat(payment.getPaymentStatus()).isEqualTo(Payment.PaymentStatus.CANCEL_REQUESTED);
    }

    @Test
    @DisplayName("requestCancel - READY면 거부되고(409) 상태는 그대로다")
    void requestCancel_ready_rejected() {

        Payment payment = readyPayment();

        assertThatThrownBy(payment::requestCancel)
                .isInstanceOf(ConflictException.class)
                .hasMessage("결제 대기 상태의 결제는 환불 요청할 수 없습니다.");
        assertThat(payment.getPaymentStatus()).isEqualTo(Payment.PaymentStatus.READY);
    }

    @Test
    @DisplayName("requestCancel - IN_PROGRESS면 거부되고(409) 상태는 그대로다")
    void requestCancel_inProgress_rejected() {

        Payment payment = inProgressPayment();

        assertThatThrownBy(payment::requestCancel)
                .isInstanceOf(ConflictException.class)
                .hasMessage("승인 진행 중 상태의 결제는 환불 요청할 수 없습니다.");
        assertThat(payment.getPaymentStatus()).isEqualTo(Payment.PaymentStatus.IN_PROGRESS);
    }

    @Test
    @DisplayName("requestCancel - 이미 환불된(CANCELED) 결제면 거부되고(409) 상태는 그대로다")
    void requestCancel_canceled_rejected() {

        Payment payment = cancelRequestedPayment();
        payment.cancel(CANCELED_AT);

        assertThatThrownBy(payment::requestCancel)
                .isInstanceOf(ConflictException.class)
                .hasMessage("결제 취소 상태의 결제는 환불 요청할 수 없습니다.");
        assertThat(payment.getPaymentStatus()).isEqualTo(Payment.PaymentStatus.CANCELED);
    }

    @Test
    @DisplayName("cancel - CANCEL_REQUESTED면 CANCELED가 되고 취소 시각이 저장된다")
    void cancel_cancelRequested_changesToCanceledWithCanceledAt() {

        Payment payment = cancelRequestedPayment();

        payment.cancel(CANCELED_AT);

        assertThat(payment.getPaymentStatus()).isEqualTo(Payment.PaymentStatus.CANCELED);
        assertThat(payment.getCanceledAt()).isEqualTo(CANCELED_AT);
    }

    @Test
    @DisplayName("cancel - 취소 시각이 없으면(null) 거부되고(400) 상태는 그대로다")
    void cancel_nullCanceledAt_rejected() {

        Payment payment = cancelRequestedPayment();

        assertThatThrownBy(() -> payment.cancel(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("취소 시각은 비워둘 수 없습니다.");
        assertThat(payment.getPaymentStatus()).isEqualTo(Payment.PaymentStatus.CANCEL_REQUESTED);
    }

    @Test
    @DisplayName("cancel - 취소할 수 없는 상태(DONE)에서 취소 시각도 없으면 상태(409)보다 값 검사(400)가 먼저다")
    void cancel_nullCanceledAtInDone_rejectedByValueCheckFirst() {

        Payment payment = donePayment();

        assertThatThrownBy(() -> payment.cancel(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("취소 시각은 비워둘 수 없습니다.");
    }

    @Test
    @DisplayName("cancel - 환불 요청 없이 DONE에서 바로 취소하면 거부되고(409) 상태 · 취소 시각은 그대로다")
    void cancel_done_rejected() {

        Payment payment = donePayment();

        assertThatThrownBy(() -> payment.cancel(CANCELED_AT))
                .isInstanceOf(ConflictException.class)
                .hasMessage("승인 완료 상태의 결제는 결제 취소할 수 없습니다.");
        assertThat(payment.getPaymentStatus()).isEqualTo(Payment.PaymentStatus.DONE);
        assertThat(payment.getCanceledAt()).isNull();
    }

    @Test
    @DisplayName("markNeedsCheck - CANCEL_REQUESTED면 NEEDS_CHECK가 되고 사유가 저장된다")
    void markNeedsCheck_cancelRequested_changesToNeedsCheckWithReason() {

        Payment payment = cancelRequestedPayment();

        payment.markNeedsCheck("환불 거부됨: TEST");

        assertThat(payment.getPaymentStatus()).isEqualTo(Payment.PaymentStatus.NEEDS_CHECK);
        assertThat(payment.getFailureMessage()).isEqualTo("환불 거부됨: TEST");
    }

    private Payment readyPayment() {

        return Payment.ready(mock(Reservation.class), Payment.Provider.TOSS, AMOUNT);
    }

    private Payment inProgressPayment() {

        Payment payment = readyPayment();
        payment.startConfirm("payment-key");
        return payment;
    }

    private Payment donePayment() {

        Payment payment = inProgressPayment();
        payment.approve(APPROVED_AT);
        return payment;
    }

    private Payment cancelRequestedPayment() {

        Payment payment = donePayment();
        payment.requestCancel();
        return payment;
    }
}
