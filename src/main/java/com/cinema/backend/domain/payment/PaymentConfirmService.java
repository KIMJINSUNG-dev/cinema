/***
 * Payment.java 엔티티 데이터에 접근하는 메서드 중 PG 호출 단계를 관리하는 서비스 클래스
 * 작성이력
 * -2026-12-29: 파일 생성 및 작성
 * -2026-12-30: 결제 처리 예외를 기존의 IllegalStateException에서 PaymentProcessingException으로 대체
 * -2026-12-30: 결제 승인 거절(PaymentGatewayException.Type.REJECTED) 확인용 로그 코드 추가
 ***/
package com.cinema.backend.domain.payment;

import com.cinema.backend.domain.payment.gateway.*;
import com.cinema.backend.domain.reservation.dto.ReservationResponse;
import com.cinema.backend.global.exception.PaymentPendingException;
import com.cinema.backend.global.exception.PaymentProcessingException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentConfirmService {

    private final PaymentTxService txService;
    private final PaymentGateway gateway;

    public ReservationResponse confirm(String email, String orderId, String paymentKey, int amount) {

        txService.prepareConfirm(email, orderId, paymentKey, amount);
        PgPaymentResult result;

        try {

            result = gateway.confirm(paymentKey, orderId, amount);
            if (result.status() != PgPaymentStatus.APPROVED) {

                txService.markNeedsCheck(orderId, "승인 응답 상태: " + result.status());
                throw new PaymentPendingException("결제 결과를 확인하고 있습니다. 잠시 후 예매 내역에서 확인해 주세요.");
            }
        } catch (PaymentGatewayException e) {

            if (e.getType() == PaymentGatewayException.Type.REJECTED) {

                log.info("PG 승인 거절, 주문 번호: {}, 코드: {}", orderId, e.getPgErrorCode());
                txService.failConfirm(orderId, e.getPgErrorCode(), e.getMessage());
                throw new IllegalArgumentException("결제가 승인되지 않았습니다: " + e.getMessage());
            }

            log.warn("결제 결과를 알 수 없음, 주문 번호: {}", orderId, e);
            throw new PaymentPendingException("결제 결과를 확인하고 있습니다. 잠시 후 예매 내역에서 확인해 주세요.");
        }

        try {

            return txService.completeConfirm(orderId, result.approvedAt());
        } catch (RuntimeException e) {

            log.error("결제 처리 실패, 주문 번호: {}", orderId, e);
            try {

                gateway.cancel(
                        paymentKey,
                        "승인 후 처리 실패로 자동 취소",
                        "compensate-" + orderId
                );

                try {

                    txService.failConfirm(
                            orderId,
                            "COMPENSATED",
                            "승인 후 반영 실패로 결제 취소"
                    );
                } catch (RuntimeException e2) {

                    log.error("결제 취소 완료, 결제 상태 기록 실패, 주문 번호: {}", orderId, e2);
                }
            } catch (RuntimeException e3) {

                log.error("결제 처리 실패로 인한 자동 취소 실패, 주문 번호: {}", orderId, e3);

                try {

                    txService.markNeedsCheck(orderId, "보상 취소 실패: " + e3.getMessage());
                } catch (RuntimeException e4) {

                    log.error("결제 처리 실패로 인한 자동 취소 실패 이력 DB 기록 실패, 주문 번호: {}", orderId, e4);
                }
            }

            throw new PaymentProcessingException(
                    "결제 처리 중 오류가 발생했습니다. 잠시 후 예매 내역을 확인해 주세요.",
                    e
            );
        }
    }
}
