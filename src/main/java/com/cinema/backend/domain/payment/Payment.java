/***
 * 결제 정보를 관리하는 엔티티 클래스
 * 작성이력
 * -2026-12-23: 파일 생성 및 작성
 * -2026-12-24: failureMessage 필드에 길이 한도 추가
 * -2026-12-25: 상태 변환 메서드 startConfirm(), approve(), fail(), markNeedsCheck() 및
 *              공통 검증 메서드 validateTransition() 추가,
 *              금액 대조 메서드 matchesAmount() 추가
 * -2027-01-02: PaymentStatus를 기존의 6단계에서 7단계 체계로 개편(CANCEL_REQUESTED 추가) 및 기존 메서드에 소급 적용,
 *              상태 변환 메서드 requestCancel(), cancel() 추가
 ***/
package com.cinema.backend.domain.payment;

import com.cinema.backend.domain.reservation.Reservation;
import com.cinema.backend.global.common.BaseEntity;
import com.cinema.backend.global.exception.ConflictException;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

@Entity
@Table(name = "payments")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Getter
public class Payment extends BaseEntity {

    private Payment(Reservation reservation, Provider provider, int amount) {

        if (reservation == null) {

            throw new IllegalArgumentException("예약정보는 비워둘 수 없습니다.");
        }

        if (provider == null) {

            throw new IllegalArgumentException("PG정보는 비워둘 수 없습니다.");
        }

        if (amount < 1) {

            throw new IllegalArgumentException("결제 금액은 1원 이상이어야 합니다.");
        }

        this.reservation = reservation;
        this.provider = provider;
        this.amount = amount;
        this.orderId = UUID.randomUUID().toString();
    }

    public static Payment ready(Reservation reservation, Provider provider, int amount) {

        return new Payment(reservation, provider, amount);
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reservation_id", nullable = false)
    private Reservation reservation;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Provider provider;

    @Column(nullable = false, unique = true, length = 64)
    private String orderId;

    @Column(unique = true, length = 200)
    private String paymentKey;

    @Column(nullable = false)
    private Integer amount;

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    private PaymentStatus paymentStatus = PaymentStatus.READY;

    private LocalDateTime approvedAt;

    private LocalDateTime canceledAt;

    private String failureCode;

    @Column(length = 510)
    private String failureMessage;

    public enum Provider {

        /***
         * PG 업체: TOSS 1곳(PG 목록 확장을 고려하여 enum 구조로 설계)
         ***/
        TOSS("토스페이먼츠");

        private final String label;

        Provider(String label) {

            this.label = label;
        }

        public String getLabel() {

            return label;
        }
    }

    public enum PaymentStatus {

        /***
         * 결제상태코드: 아래 7단계 체계
         * READY:            주문 번호 발급됨(고객이 결제 진행 중)
         * IN_PROGRESS:      서버가 승인 API 호출 중
         * DONE:             승인 완료
         * FAILED:           승인 거절 · 금액 불일치 · 기한 만료 · 재시도로 대체
         * CANCEL_REQUESTED: 환불 요청, PG 취소 대기
         * CANCELED:         승인 후 취소(환불)
         * NEEDS_CHECK:      결과를 알 수 없거나 보상 취소 실패 · 환불 거절
         ***/
        READY("결제 대기"),
        IN_PROGRESS("승인 진행 중"),
        DONE("승인 완료"),
        FAILED("결제 실패"),
        CANCEL_REQUESTED("환불 요청"),
        CANCELED("결제 취소"),
        NEEDS_CHECK("확인 필요");

        private final String label;

        PaymentStatus(String label) {

            this.label = label;
        }

        public String getLabel() {

            return label;
        }
    }

    public void startConfirm(String paymentKey) {

        if (paymentKey == null || paymentKey.isBlank()) {

            throw new IllegalArgumentException("결제 키는 비워둘 수 없습니다.");
        }

        validateTransition("승인 요청", EnumSet.of(PaymentStatus.READY));

        this.paymentKey = paymentKey;
        this.paymentStatus = PaymentStatus.IN_PROGRESS;
    }

    public void approve(LocalDateTime approvedAt) {

        if (approvedAt == null) {

            throw new IllegalArgumentException("승인 시각은 비워둘 수 없습니다.");
        }

        validateTransition("승인", EnumSet.of(PaymentStatus.IN_PROGRESS));

        this.approvedAt = approvedAt;
        this.paymentStatus = PaymentStatus.DONE;
    }

    public void fail(String failureCode, String failureMessage) {

        validateTransition("실패 처리", EnumSet.of(PaymentStatus.READY, PaymentStatus.IN_PROGRESS));

        this.failureCode = failureCode;
        this.failureMessage = failureMessage;
        this.paymentStatus = PaymentStatus.FAILED;
    }

    public void requestCancel() {

        validateTransition("환불 요청", EnumSet.of(PaymentStatus.DONE, PaymentStatus.CANCEL_REQUESTED));

        this.paymentStatus = PaymentStatus.CANCEL_REQUESTED;
    }

    public void cancel(LocalDateTime canceledAt) {

        if (canceledAt == null) {

            throw new IllegalArgumentException("취소 시각은 비워둘 수 없습니다.");
        }

        validateTransition("결제 취소", EnumSet.of(PaymentStatus.CANCEL_REQUESTED));

        this.canceledAt = canceledAt;
        this.paymentStatus = PaymentStatus.CANCELED;
    }

    public void markNeedsCheck(String reason) {

        validateTransition("확인 필요 표시", EnumSet.of(PaymentStatus.IN_PROGRESS, PaymentStatus.CANCEL_REQUESTED));

        this.failureMessage = reason;
        this.paymentStatus = PaymentStatus.NEEDS_CHECK;
    }

    private void validateTransition(String action, Set<PaymentStatus> allowedFrom) {

        if (!allowedFrom.contains(this.paymentStatus)) {

            throw new ConflictException(
                    String.format(
                            "%s 상태의 결제는 %s할 수 없습니다.",
                            this.paymentStatus.getLabel(),
                            action
                    )
            );
        }
    }

    public boolean matchesAmount(int amount) {

        return this.amount.intValue() == amount;
    }
}
