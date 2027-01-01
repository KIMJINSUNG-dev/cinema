/***
 * Reservation.java 엔티티 데이터 중 만료 처리 관련 데이터에 접근하는 트랜잭션 메서드를 관리하는 서비스 클래스
 * -스케줄러 서비스와 분리한 이유: 별도 클래스로 분리하여 외부 메서드를 호출하는 구조로 만들어야 트랜잭션이 의도대로 동작
 * 작성이력
 * -2027-01-01: 파일 생성 및 작성
 ***/
package com.cinema.backend.domain.reservation;

import com.cinema.backend.domain.payment.Payment;
import com.cinema.backend.domain.payment.PaymentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class ReservationExpiryService {

    private final ReservationRepository reservationRepository;
    private final PaymentRepository paymentRepository;

    @Value("${cinema.reservation.expiry-batch-size}")
    private int expiryBatchSize;

    public List<Long> findExpiryTargetIds(LocalDateTime now) {

        return reservationRepository.findExpiredPendingIds(
                Reservation.ReservationStatus.PENDING,
                Payment.PaymentStatus.IN_PROGRESS,
                now,
                Limit.of(expiryBatchSize)
        );
    }

    // 예약 잠금 -> 재확인 -> 결제 잠금 -> 승인 진행 중이면 건너뜀
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public boolean expireOne(Long reservationId, LocalDateTime now) {

        Reservation reservation = reservationRepository.findByIdForUpdate(reservationId)
                .orElseThrow(() -> new IllegalStateException("존재하지 않는 예약정보입니다."));

        if (
                reservation.getReservationStatus() != Reservation.ReservationStatus.PENDING
                        || reservation.getExpiresAt() == null
                        || reservation.getExpiresAt().isAfter(now)
        ) {

            return false;
        }

        List<Payment> paymentList = paymentRepository.findByReservationIdForUpdate(reservationId);

        boolean includingInProgress = paymentList.stream()
                .anyMatch(p -> p.getPaymentStatus() == Payment.PaymentStatus.IN_PROGRESS);

        if (includingInProgress) {

            return false;
        }

        reservation.expire();

        paymentList.stream()
                .filter(p -> p.getPaymentStatus() == Payment.PaymentStatus.READY)
                .forEach(p -> p.fail("EXPIRED", "결제 기한 만료"));

        return true;
    }
}
