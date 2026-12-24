/***
 * 결제 상태를 구분하는 enum
 *
 * enum          상태          PG(토스페이먼츠) 상태
 * APPROVED      승인 완료      DONE
 * CANCELED      취소됨         CANCELED, PARTIAL_CANCELED
 * NOT_APPROVED  승인 전        READY, IN_PROGRESS, WAITING_FOR_DEPOSIT
 * FAILED        승인 실패·만료  ABORTED, EXPIRED
 *
 * 작성이력
 * -2026-12-24: 파일 생성 및 작성
 ***/
package com.cinema.backend.domain.payment.gateway;

public enum PgPaymentStatus {

    APPROVED, CANCELED, NOT_APPROVED, FAILED;
}
