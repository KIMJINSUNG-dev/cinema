/***
 * Payment.java 엔티티에 대한 데이터 접근을 담당하는 인터페이스
 * 작성이력
 * -2026-12-23: 파일 생성 및 작성
 * -2026-12-25: 결제 승인을 위한 메서드 작성
 *              -findReservationIdByOrderId()
 *              -findByOrderIdForUpdate()
 * -2027-01-01: 만료된 예약 처리를 위한 findByReservationIdForUpdate() 메서드 작성
 ***/
package com.cinema.backend.domain.payment;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface PaymentRepository extends JpaRepository<Payment, Long> {

    // 엔티티를 올리지 않고 id만 조회: 1차 캐시에 결제가 먼저 올라가면 잠금 뒤에도 옛 상태가 보이기 때문
    @Query("select p.reservation.id from Payment p where p.orderId = :orderId")
    Optional<Long> findReservationIdByOrderId(@Param("orderId") String orderId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Payment p where p.orderId = :orderId")
    Optional<Payment> findByOrderIdForUpdate(@Param("orderId") String orderId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Payment p where p.reservation.id = :reservationId")
    List<Payment> findByReservationIdForUpdate(@Param("reservationId") Long reservationId);
}
