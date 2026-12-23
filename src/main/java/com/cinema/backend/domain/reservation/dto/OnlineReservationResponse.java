/***
 * ReservationService.java를 통해 프론트엔드로 반환하는 응답 객체를 생성하는 클래스(온라인 예약 전용)
 * 작성이력
 * -2026-12-23: 파일 생성 및 작성
 ***/
package com.cinema.backend.domain.reservation.dto;

import com.cinema.backend.domain.payment.Payment;
import com.cinema.backend.domain.reservation.Reservation;
import lombok.Getter;

@Getter
public class OnlineReservationResponse extends ReservationResponse {

    private String orderId;
    private String orderName;

    public OnlineReservationResponse(Reservation reservation, Payment payment) {

        super(reservation);
        if (payment != null) {

            this.orderId = payment.getOrderId();
            this.orderName =
                    reservation.getShowtime().getMovie().getName()
                            + ": "
                            + reservation.getReservationSeats().size()
                            + "매";
        }
    }
}
