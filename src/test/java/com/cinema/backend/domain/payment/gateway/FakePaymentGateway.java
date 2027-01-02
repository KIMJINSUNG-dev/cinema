/***
 * PaymentGateway의 테스트용 가짜 구현체
 * [AI 초안] 7-3 ⑤ 테스트용 가짜 PG + 결제 승인 테스트 작성
 * - confirm() · cancel()의 결과를 테스트가 지정할 수 있게 하고(승인 성공 · approvedAt null · APPROVED가 아닌 상태 ·
 *   거절 · 결과 불명 5가지, 취소 성공 · CANCELED가 아닌 상태 · 거절 · 결과 불명 4가지), 호출 횟수와 마지막 인자(confirm의 paymentKey · orderId · amount,
 *   cancel의 idempotencyKey 포함)를 기록한다.
 * - PaymentGatewayException은 운영 코드와 같은 생성 방식(rejected() · unknown())을 그대로 사용한다.
 * - findByOrderId()는 이번 작업(7-3)에서 쓰지 않아 항상 빈 값을 반환한다(7-6에서 필요해지면 확장).
 * 작성이력
 * -2026-12-30: 파일 생성 및 작성
 * -2026-12-30: 리뷰 반영 — confirm()의 마지막 인자(paymentKey · orderId · amount)도 기록하도록 추가
 * -2027-01-02: 7-5 환불 테스트(ReservationCancelTest)용으로 cancel() 보강 [AI 초안]
 *              - 성공 여부(boolean) 대신 confirm()과 같은 방식(CancelMode)으로 변경, 거절 · 응답 상태 지정 추가
 *              - 호출 기록을 지우지 않고 성공으로 되돌리는 setCancelSucceeds() 추가(재시도 시나리오용)
 *              - cancel() 처리 중에 실행할 동작(setOnCancel()) 추가(PG 취소 성공 직후의 장애 시나리오용)
 ***/
package com.cinema.backend.domain.payment.gateway;

import com.cinema.backend.domain.payment.Payment;

import java.time.LocalDateTime;
import java.util.Optional;

public class FakePaymentGateway implements PaymentGateway {

    private enum ConfirmMode {

        APPROVED, APPROVED_NULL_APPROVED_AT, NOT_APPROVED, REJECTED, UNKNOWN
    }

    private enum CancelMode {

        CANCELED, NOT_CANCELED, REJECTED, UNKNOWN
    }

    private ConfirmMode confirmMode;
    private LocalDateTime approvedAt;
    private PgPaymentStatus notApprovedStatus;
    private String rejectedPgErrorCode;
    private String rejectedMessage;
    private String unknownMessage;
    private Throwable unknownCause;

    private CancelMode cancelMode;
    private PgPaymentStatus notCanceledStatus;
    private String cancelRejectedPgErrorCode;
    private String cancelFailureMessage;
    private Runnable onCancel;

    private int confirmCallCount;
    private String lastConfirmPaymentKey;
    private String lastConfirmOrderId;
    private int lastConfirmAmount;

    private int cancelCallCount;
    private String lastCancelPaymentKey;
    private String lastCancelReason;
    private String lastCancelIdempotencyKey;

    public FakePaymentGateway() {

        reset();
    }

    // 기본 상태(승인 성공 · 취소 성공)와 호출 기록 초기화
    public void reset() {

        confirmMode = ConfirmMode.APPROVED;
        approvedAt = LocalDateTime.now().withNano(0);
        notApprovedStatus = PgPaymentStatus.NOT_APPROVED;
        rejectedPgErrorCode = null;
        rejectedMessage = null;
        unknownMessage = null;
        unknownCause = null;

        cancelMode = CancelMode.CANCELED;
        notCanceledStatus = null;
        cancelRejectedPgErrorCode = null;
        cancelFailureMessage = null;
        onCancel = null;

        confirmCallCount = 0;
        lastConfirmPaymentKey = null;
        lastConfirmOrderId = null;
        lastConfirmAmount = 0;

        cancelCallCount = 0;
        lastCancelPaymentKey = null;
        lastCancelReason = null;
        lastCancelIdempotencyKey = null;
    }

    public void setConfirmApproved(LocalDateTime approvedAt) {

        this.confirmMode = ConfirmMode.APPROVED;
        this.approvedAt = approvedAt;
    }

    public void setConfirmApprovedWithNullApprovedAt() {

        this.confirmMode = ConfirmMode.APPROVED_NULL_APPROVED_AT;
    }

    public void setConfirmNotApproved(PgPaymentStatus status) {

        this.confirmMode = ConfirmMode.NOT_APPROVED;
        this.notApprovedStatus = status;
    }

    public void setConfirmRejected(String pgErrorCode, String message) {

        this.confirmMode = ConfirmMode.REJECTED;
        this.rejectedPgErrorCode = pgErrorCode;
        this.rejectedMessage = message;
    }

    public void setConfirmUnknown(String message, Throwable cause) {

        this.confirmMode = ConfirmMode.UNKNOWN;
        this.unknownMessage = message;
        this.unknownCause = cause;
    }

    // 호출 기록은 그대로 두고 취소 결과만 성공으로 되돌림 (기록까지 지우려면 reset())
    public void setCancelSucceeds() {

        this.cancelMode = CancelMode.CANCELED;
    }

    // 예외 없이 응답은 왔지만 상태가 CANCELED가 아닌 경우
    public void setCancelNotCanceled(PgPaymentStatus status) {

        this.cancelMode = CancelMode.NOT_CANCELED;
        this.notCanceledStatus = status;
    }

    public void setCancelRejected(String pgErrorCode, String message) {

        this.cancelMode = CancelMode.REJECTED;
        this.cancelRejectedPgErrorCode = pgErrorCode;
        this.cancelFailureMessage = message;
    }

    // 결과 불명(UNKNOWN)으로 실패
    public void setCancelFails(String message) {

        this.cancelMode = CancelMode.UNKNOWN;
        this.cancelFailureMessage = message;
    }

    // cancel()이 결과를 반환(또는 예외를 발생)하기 직전에 실행할 동작
    public void setOnCancel(Runnable onCancel) {

        this.onCancel = onCancel;
    }

    public LocalDateTime getApprovedAt() {

        return approvedAt;
    }

    public int getConfirmCallCount() {

        return confirmCallCount;
    }

    public String getLastConfirmPaymentKey() {

        return lastConfirmPaymentKey;
    }

    public String getLastConfirmOrderId() {

        return lastConfirmOrderId;
    }

    public int getLastConfirmAmount() {

        return lastConfirmAmount;
    }

    public int getCancelCallCount() {

        return cancelCallCount;
    }

    public String getLastCancelPaymentKey() {

        return lastCancelPaymentKey;
    }

    public String getLastCancelReason() {

        return lastCancelReason;
    }

    public String getLastCancelIdempotencyKey() {

        return lastCancelIdempotencyKey;
    }

    @Override
    public PgPaymentResult confirm(String paymentKey, String orderId, int amount) {

        confirmCallCount++;
        lastConfirmPaymentKey = paymentKey;
        lastConfirmOrderId = orderId;
        lastConfirmAmount = amount;

        return switch (confirmMode) {

            case APPROVED ->
                    new PgPaymentResult(paymentKey, orderId, PgPaymentStatus.APPROVED, amount, approvedAt);
            case APPROVED_NULL_APPROVED_AT ->
                    new PgPaymentResult(paymentKey, orderId, PgPaymentStatus.APPROVED, amount, null);
            case NOT_APPROVED ->
                    new PgPaymentResult(paymentKey, orderId, notApprovedStatus, amount, null);
            case REJECTED ->
                    throw PaymentGatewayException.rejected(rejectedPgErrorCode, rejectedMessage);
            case UNKNOWN ->
                    throw PaymentGatewayException.unknown(unknownMessage, unknownCause);
        };
    }

    @Override
    public PgPaymentResult cancel(String paymentKey, String cancelReason, String idempotencyKey) {

        cancelCallCount++;
        lastCancelPaymentKey = paymentKey;
        lastCancelReason = cancelReason;
        lastCancelIdempotencyKey = idempotencyKey;

        if (onCancel != null) {

            onCancel.run();
        }

        return switch (cancelMode) {

            case CANCELED ->
                    new PgPaymentResult(paymentKey, null, PgPaymentStatus.CANCELED, 0, LocalDateTime.now());
            case NOT_CANCELED ->
                    new PgPaymentResult(paymentKey, null, notCanceledStatus, 0, LocalDateTime.now());
            case REJECTED ->
                    throw PaymentGatewayException.rejected(cancelRejectedPgErrorCode, cancelFailureMessage);
            case UNKNOWN ->
                    throw PaymentGatewayException.unknown(cancelFailureMessage, null);
        };
    }

    @Override
    public Optional<PgPaymentResult> findByOrderId(String orderId) {

        return Optional.empty();
    }

    @Override
    public Payment.Provider provider() {

        return Payment.Provider.TOSS;
    }
}
