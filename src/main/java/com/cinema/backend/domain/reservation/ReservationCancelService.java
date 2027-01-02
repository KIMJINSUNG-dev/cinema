/***
 * ReservationService.java와 PaymentGateway.java의 예약 취소 논리를 순서대로 조립하는 서비스 클래스
 * PG 호출(PaymentGateway.java)을 트랜잭션 바깥에 두기 위해 서비스를 조립하는 별도의 클래스를 작성함
 * 작성이력
 * -2027-01-02: 파일 생성 및 작성
 ***/
package com.cinema.backend.domain.reservation;

import com.cinema.backend.domain.payment.gateway.PaymentGateway;
import com.cinema.backend.domain.payment.gateway.PaymentGatewayException;
import com.cinema.backend.domain.payment.gateway.PgPaymentResult;
import com.cinema.backend.domain.payment.gateway.PgPaymentStatus;
import com.cinema.backend.domain.reservation.dto.CancelPreparation;
import com.cinema.backend.domain.reservation.dto.ReservationResponse;
import com.cinema.backend.global.exception.PaymentPendingException;
import com.cinema.backend.global.exception.PaymentProcessingException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@Slf4j
public class ReservationCancelService {

    private final ReservationService reservationService;
    private final PaymentGateway gateway;

    public ReservationResponse cancelMyReservation(String email, Long id) {

        CancelPreparation prep = reservationService.prepareMyCancel(email, id);
        return finishCancel(prep, "고객 요청 취소");
    }

    public ReservationResponse cancelReservation(Long id) {

        CancelPreparation prep = reservationService.prepareStaffCancel(id);
        return finishCancel(prep, "매표소 취소");
    }

    private ReservationResponse finishCancel(CancelPreparation prep, String reason) {

        if (!prep.refundRequired()) {

            return prep.reservationResponse();
        }

        PgPaymentResult result;

        try {

            result = gateway.cancel(prep.paymentKey(), reason, "cancel-" + prep.orderId());
        } catch (PaymentGatewayException e1) {

            if (e1.getType() == PaymentGatewayException.Type.REJECTED) {

                log.error("환불 거부됨: 주문 번호: {}, PG 코드: {}", prep.orderId(), e1.getPgErrorCode(), e1);
                try {

                    reservationService.markCancelNeedsCheck(
                            prep.reservationId(),
                            "환불 거부됨: " + e1.getPgErrorCode()
                    );
                } catch (RuntimeException e2) {

                    log.error(
                            "환불 거부로 인한 결제 상태 확인 필요로 변경 시도 중 예외 발생: 주문 번호: {}",
                            prep.orderId(),
                            e2
                    );
                    throw new PaymentProcessingException("환불 처리 중 문제가 발생했습니다. 고객센터로 문의해 주세요.", e1);
                }
                throw new PaymentProcessingException("환불 처리 중 문제가 발생했습니다. 고객센터로 문의해 주세요.", e1);
            }

            log.warn("환불 결과 알 수 없음: 주문 번호: {}", prep.orderId(), e1);

            throw new PaymentPendingException("환불 결과를 확인하고 있습니다. 잠시 후 다시 시도해 주세요.");
        }

        if (result.status() != PgPaymentStatus.CANCELED) {

            log.error(
                    "PG 응답 이상 확인, 환불 상태 확인 필요: 주문 번호: {}, 응답 상태: {}",
                    prep.orderId(),
                    result.status()
            );

            try {

                reservationService.markCancelNeedsCheck(
                        prep.reservationId(),
                        "PG 응답 이상 확인, 환불 상태 확인 필요: " + result.status()
                );
            } catch (RuntimeException e) {

                log.error(
                        "PG 응답 이상으로 인한 환불 상태 확인 필요로 변경 시도 중 예외 발생: 주문 번호: {}",
                        prep.orderId(),
                        e
                );
                throw new PaymentProcessingException("환불 처리 중 문제가 발생했습니다. 고객센터로 문의해 주세요.", e);
            }
            throw new PaymentProcessingException("환불 처리 중 문제가 발생했습니다. 고객센터로 문의해 주세요.");
        }

        try {

            return reservationService.completeCancel(prep.reservationId());
        } catch (RuntimeException e) {

            log.error("환불 완료 후 예약 취소 처리 중 오류 발생: 주문 번호: {}", prep.orderId(), e);
            throw new PaymentProcessingException("취소 처리 중 오류가 발생했습니다. 잠시 후 다시 시도해 주세요.", e);
        }
    }
}
