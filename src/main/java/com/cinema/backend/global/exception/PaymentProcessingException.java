/***
 * 결제 과정에서 발생하는 문제를 담당하는 예외 클래스
 * (HttpStatus.INTERNAL_SERVER_ERROR, 500)
 * 예외 메시지를 그대로 응답(취소 후 안내)
 * 작성이력
 * -2026-12-30: 파일 생성 및 작성
 ***/
package com.cinema.backend.global.exception;

public class PaymentProcessingException extends RuntimeException {

    public PaymentProcessingException(String message) {

        super(message);
    }

    public PaymentProcessingException(String message, Throwable cause) {

        super(message, cause);
    }
}
