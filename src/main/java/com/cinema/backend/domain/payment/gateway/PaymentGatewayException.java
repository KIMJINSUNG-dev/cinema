/***
 * PG 통신 과정 예외 클래스
 * HTTP 응답으로 즉시 이행하지 않으며 서비스가 직접 처리,
 * 때문에 GlobalExceptionHandler에 등록하지 않음
 * 작성이력
 * -2026-12-24: 파일 생성 및 작성
 ***/
package com.cinema.backend.domain.payment.gateway;

import lombok.Getter;

@Getter
public class PaymentGatewayException extends RuntimeException {

    public enum Type {

        /***
         * REJECTED: PG 거절 -> FAILED
         * UNKNOWN:  결과를 알 수 없음 -> 조회 / NEEDS_CHECK
         ***/
        REJECTED, UNKNOWN
    }

    private final Type type;
    private final String pgErrorCode;

    private PaymentGatewayException(Type type, String pgErrorCode, String message, Throwable cause) {

        super(message, cause);
        this.type = type;
        this.pgErrorCode = pgErrorCode;
    }

    public static PaymentGatewayException rejected(String pgErrorCode, String message) {

        return new PaymentGatewayException(Type.REJECTED, pgErrorCode, message, null);
    }

    public static PaymentGatewayException unknown(String message, Throwable cause) {

        return new PaymentGatewayException(Type.UNKNOWN, null, message, cause);
    }
}
