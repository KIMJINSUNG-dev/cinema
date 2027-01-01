/***
 * Reservation.java 엔티티에 대한 데이터 접근을 담당하는 인터페이스
 * 작성이력
 * -2026-09-05: 파일 생성 및 작성
 * -2026-10-31: 예매 내역 조회 API를 위한 findByMemberId() 메서드 작성
 *              (고객용 · 직원용 목록 조회가 공통으로 사용, 정렬 · 페이지 크기는 Pageable로 전달받음)
 * -2026-11-05: N+1 문제 해결을 위해 findByMemberId() 메서드에 @EntityGraph 어노테이션 적용
 * -2026-12-25: 결제 승인을 위한 findByIdForUpdate() 메서드 작성
 * -2027-01-01: 만료된 예약 처리를 위한 findExpiredPendingIds() 메서드 작성
 ***/
package com.cinema.backend.domain.reservation;

import com.cinema.backend.domain.payment.Payment;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface ReservationRepository extends JpaRepository<Reservation, Long> {

    @EntityGraph(attributePaths = {"showtime", "showtime.movie", "showtime.screen"})
    Page<Reservation> findByMemberId(Long memberId, Pageable pageable);

    // 잠금 순서 규칙: 예약 → 결제(승인 · 만료 · 취소 모두). 반대 순서로 잠그면 교착 상태
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Reservation r where r.id = :id")
    Optional<Reservation> findByIdForUpdate(@Param("id") Long id);

    // r.id: 영속성 컨텍스트에 reservation 객체를 올리지 않기 위해 reservation을 직접 호출하지 않고 id만 호출
    // reservationStatus: PENDING
    // expiresAt: baseTime
    // payment(p): paymentStatus == IN_PROGRESS 결제 없을 것
    // expiresAt: 오래된 순으로 정렬
    // limit: N(limit)건 조회
    @Query("""
            select r.id from Reservation r
            where r.reservationStatus = :reservationStatus
                and r.expiresAt < :baseTime
                and not exists (
                    select p.id from Payment p
                    where p.reservation = r
                        and p.paymentStatus = :paymentStatus
                )
            order by r.expiresAt
            """)
    List<Long> findExpiredPendingIds(
            @Param("reservationStatus") Reservation.ReservationStatus reservationStatus,
            @Param("paymentStatus") Payment.PaymentStatus paymentStatus,
            @Param("baseTime") LocalDateTime baseTime,
            Limit limit
    );
}
