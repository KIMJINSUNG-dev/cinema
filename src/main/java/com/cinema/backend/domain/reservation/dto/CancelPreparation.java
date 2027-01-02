/***
 * PG 취소 준비 결과를 담는 레코드
 * 취소 완료: done()
 * 환불 필요: needsRefund()
 * 작성이력
 * -2027-01-02: 파일 생성 및 작성
 ***/
package com.cinema.backend.domain.reservation.dto;

public record CancelPreparation(
        ReservationResponse reservationResponse,
        Long reservationId,
        String paymentKey,
        String orderId
) {

    public static CancelPreparation done(ReservationResponse response) {

        return new CancelPreparation(response, null, null, null);
    }

    public static CancelPreparation needsRefund(Long reservationId, String paymentKey, String orderId) {

        return new CancelPreparation(null, reservationId, paymentKey, orderId);
    }

    public boolean refundRequired() {

        return reservationResponse == null;
    }
}
