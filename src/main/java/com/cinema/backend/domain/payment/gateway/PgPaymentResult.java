/***
 * PG 요청 결과를 담는 레코드
 * 작성이력
 * -2026-12-24: 파일 생성 및 작성
 ***/
package com.cinema.backend.domain.payment.gateway;

import java.time.LocalDateTime;

public record PgPaymentResult(
        String paymentKey,
        String orderId,
        PgPaymentStatus status,
        int totalAmount,
        LocalDateTime approvedAt
) {


}
