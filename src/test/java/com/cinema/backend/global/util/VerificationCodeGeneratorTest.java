/***
 * VerificationCodeGenerator.java의 인증 코드 생성 규칙을 검증하는 단위 테스트(Spring · DB 없이 실행)를
 * 담당하는 클래스
 * [AI 초안] 인증 코드 생성 유틸 테스트 작성
 * - 인증 코드 값은 출력 · 로그에 남기지 않고 정규식 매칭 결과만 단언함
 * 작성이력
 * -2026-12-18: 파일 생성 및 작성
 ***/
package com.cinema.backend.global.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static com.cinema.backend.global.util.VerificationCodeGenerator.generate;
import static org.assertj.core.api.Assertions.assertThat;

class VerificationCodeGeneratorTest {

    @Test
    @DisplayName("generate - 여러 번 생성해도 항상 숫자 6자리(앞자리 0 포함 가능)")
    void generate_calledManyTimes_alwaysReturnsSixDigitNumericString() {

        for (int i = 0; i < 1000; i++) {

            assertThat(generate()).matches("\\d{6}");
        }
    }
}
