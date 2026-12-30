/***
 * 결제 결과에서 발생하는 문제를 담당하는 예외 클래스
 * (HttpStatus.XXXXXX, xxx) 미정
 * 작성이력
 * -2026-12-29: 파일 생성 및 작성
 ***/
package com.cinema.backend.global.exception;

public class PaymentPendingException extends RuntimeException {

    public PaymentPendingException(String message) {

        super(message);
    }
}
