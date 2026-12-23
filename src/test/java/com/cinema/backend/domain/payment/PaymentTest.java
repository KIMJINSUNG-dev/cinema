/***
 * Payment.java의 생성 규칙(ready())을 검증하는 단위 테스트(Spring · DB 없이 실행)를 담당하는 클래스
 * [AI 초안] 7-1 결제 엔티티 · 예약 결제 기한 테스트 작성
 * (ReservationTest.java와 같이 Reservation은 필드를 읽지 않아 mock()으로 대체함)
 * 작성이력
 * -2026-12-23: 파일 생성 및 작성
 ***/
package com.cinema.backend.domain.payment;

import com.cinema.backend.domain.reservation.Reservation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class PaymentTest {

    private static final int AMOUNT = 10000;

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
}
