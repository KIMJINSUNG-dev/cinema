/***
 * Payment.java 엔티티 데이터에 접근하는 메서드 중 트랜잭션 단계를 관리하는 서비스 클래스
 * 작성이력
 * -2026-12-29: 파일 생성 및 작성
 ***/
package com.cinema.backend.domain.payment;

import com.cinema.backend.domain.reservation.Reservation;
import com.cinema.backend.domain.reservation.ReservationRepository;
import com.cinema.backend.domain.reservation.dto.ReservationResponse;
import com.cinema.backend.global.exception.ConflictException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentTxService {

    private final PaymentRepository paymentRepository;
    private final ReservationRepository reservationRepository;

    private Payment lockPayment(String orderId) {

        Long reservationId = paymentRepository.findReservationIdByOrderId(orderId)
                .orElseThrow(() -> new IllegalArgumentException("존재하지 않는 주문입니다."));

        // 예약정보를 잠그기 위해 메서드 호출만 하고 별도의 변수에 담지는 않음
        reservationRepository.findByIdForUpdate(reservationId)
                .orElseThrow(() -> new IllegalStateException("존재하지 않는 예약정보입니다."));

        return paymentRepository.findByOrderIdForUpdate(orderId)
                .orElseThrow(() -> new IllegalStateException("존재하지 않는 결제내역입니다."));
    }

    // 결제 잠금 이후의 예약 확인이 최신 커밋을 보도록 READ_COMMITTED 지정
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void prepareConfirm(String email, String orderId, String paymentKey, int amount) {

        Payment payment = lockPayment(orderId);
        Reservation reservation = payment.getReservation();

        if (!reservation.getMember().getEmail().equals(email)) {

            throw new AccessDeniedException("권한이 없습니다.");
        }

        if (payment.getPaymentStatus() != Payment.PaymentStatus.READY) {

            if (payment.getPaymentStatus() == Payment.PaymentStatus.DONE) {

                throw new ConflictException("이미 완료된 결제입니다.");
            }

            if (payment.getPaymentStatus() == Payment.PaymentStatus.IN_PROGRESS) {

                throw new ConflictException("결제를 처리하고 있습니다. 잠시 후 예매 내역을 확인해 주세요.");
            }

            throw new ConflictException("처리할 수 없는 결제입니다.");
        }

        if (reservation.getReservationStatus() != Reservation.ReservationStatus.PENDING
                || reservation.getExpiresAt().isBefore(LocalDateTime.now())) {

            throw new ConflictException("결제 기한이 지났습니다. 다시 예매해 주세요.");
        }

        if (!payment.matchesAmount(amount)) {

            log.warn("주문번호: {}, 예약금액: {}, 결제시도금액: {}", orderId, payment.getAmount(), amount);
            throw new IllegalArgumentException("결제 금액이 올바르지 않습니다.");
        }

        payment.startConfirm(paymentKey);
    }

    @Transactional
    public ReservationResponse completeConfirm(String orderId, LocalDateTime approvedAt) {

        Payment payment = lockPayment(orderId);
        payment.approve(approvedAt);

        Reservation reservation = payment.getReservation();
        reservation.confirm();

        return new ReservationResponse(reservation);
    }

    @Transactional
    public void failConfirm(String orderId, String failureCode, String failureMessage) {

        Payment payment = lockPayment(orderId);

        payment.fail(failureCode, failureMessage);
    }

    @Transactional
    public void markNeedsCheck(String orderId, String reason) {

        Payment payment = lockPayment(orderId);

        payment.markNeedsCheck(reason);
    }
}
