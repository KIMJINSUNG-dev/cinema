/***
 * 요청 시 권한 없음을 나타내는 예외 클래스
 * (HttpStatus.FORBIDDEN, 403)
 * 사유를 응답에 전달해야 하는 403에 사용, 소유권 등 일반 권한 거부는 AccessDeniedException
 * 작성이력
 * -2026-12-15: 파일 생성 및 작성
 ***/
package com.cinema.backend.global.exception;

public class ForbiddenException extends RuntimeException {

    public ForbiddenException(String message) {

        super(message);
    }
}
