/***
 * 인증 코드 생성을 담당하는 공통 유틸 클래스
 * 작성이력
 * -2026-12-18: 파일 생성 및 작성
 ***/
package com.cinema.backend.global.util;

import java.security.SecureRandom;

public final class VerificationCodeGenerator {

    private VerificationCodeGenerator() {

        // 객체 생성 방지용 private 기본 생성자
    }

    private static final SecureRandom RANDOM = new SecureRandom();

    public static String generate() {

        return String.format("%06d", RANDOM.nextInt(1_000_000));
    }
}
