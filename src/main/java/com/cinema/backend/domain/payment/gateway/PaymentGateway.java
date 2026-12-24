/***
 * PG에 대한 요청을 정의하는 인터페이스
 *
 * confirm():       결제 승인
 * cancel():        결제 취소
 * findByOrderId(): 결제 조회
 * provider():      구현체의 PG 업체 반환(결제 생성 시 기록)
 *
 * 작성이력
 * -2026-12-24: 파일 생성 및 작성
 ***/
package com.cinema.backend.domain.payment.gateway;

import com.cinema.backend.domain.payment.Payment;

import java.util.Optional;

public interface PaymentGateway {

    PgPaymentResult confirm(String paymentKey, String orderId, int amount);
    PgPaymentResult cancel(String paymentKey, String cancelReason, String idempotencyKey);
    Optional<PgPaymentResult> findByOrderId(String orderId);
    Payment.Provider provider();
}
