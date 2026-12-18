/***
 * RecoveryEmailConfirmRequest.java의 입력값 검증 규칙을 확인하는 단위 테스트(Spring 컨텍스트 없이
 * jakarta.validation.Validator로 실행)를 담당하는 클래스
 * [AI 초안] 보조 이메일 등록 확인 요청 입력 규칙 테스트 작성
 * - 검증 규칙 · 문구는 PasswordResetConfirmRequest.java의 인증 코드 규칙과 같음
 * 작성이력
 * -2026-12-18: 파일 생성 및 작성
 ***/
package com.cinema.backend.domain.member.dto;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class RecoveryEmailConfirmRequestTest {

    private static ValidatorFactory validatorFactory;
    private static Validator validator;

    @BeforeAll
    static void setUpValidator() {

        validatorFactory = Validation.buildDefaultValidatorFactory();
        validator = validatorFactory.getValidator();
    }

    @AfterAll
    static void closeValidatorFactory() {

        validatorFactory.close();
    }

    private Set<ConstraintViolation<RecoveryEmailConfirmRequest>> validate(RecoveryEmailConfirmRequest request) {

        return validator.validate(request);
    }

    // ===== 인증 코드 - 통과 =====

    @Test
    @DisplayName("인증 코드 - 숫자 6자리면 통과")
    void code_sixDigits_valid() {

        RecoveryEmailConfirmRequest request = new RecoveryEmailConfirmRequest("123456");

        assertThat(validate(request)).isEmpty();
    }

    // ===== 인증 코드 - 실패 =====

    @Test
    @DisplayName("인증 코드 - 빈 값이면 필수 입력 위반 메시지로 실패")
    void code_blank_rejectedWithNotBlankMessage() {

        RecoveryEmailConfirmRequest request = new RecoveryEmailConfirmRequest("");

        assertThat(validate(request))
                .extracting(ConstraintViolation::getMessage)
                .contains("인증 코드를 입력해 주세요.");
    }

    @Test
    @DisplayName("인증 코드 - 5자리(길이 미달)면 형식 위반 메시지로 실패")
    void code_length5_rejectedWithPatternMessage() {

        RecoveryEmailConfirmRequest request = new RecoveryEmailConfirmRequest("12345");

        assertThat(validate(request))
                .extracting(ConstraintViolation::getMessage)
                .contains("인증 코드는 숫자 6자리로 입력해 주세요.");
    }

    @Test
    @DisplayName("인증 코드 - 7자리(길이 초과)면 형식 위반 메시지로 실패")
    void code_length7_rejectedWithPatternMessage() {

        RecoveryEmailConfirmRequest request = new RecoveryEmailConfirmRequest("1234567");

        assertThat(validate(request))
                .extracting(ConstraintViolation::getMessage)
                .contains("인증 코드는 숫자 6자리로 입력해 주세요.");
    }

    @Test
    @DisplayName("인증 코드 - 숫자가 아닌 문자가 섞이면 형식 위반 메시지로 실패")
    void code_containsNonDigit_rejectedWithPatternMessage() {

        RecoveryEmailConfirmRequest request = new RecoveryEmailConfirmRequest("12345a");

        assertThat(validate(request))
                .extracting(ConstraintViolation::getMessage)
                .contains("인증 코드는 숫자 6자리로 입력해 주세요.");
    }
}
