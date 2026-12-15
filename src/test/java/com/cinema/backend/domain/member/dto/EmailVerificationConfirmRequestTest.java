/***
 * EmailVerificationConfirmRequest.java의 입력값 검증 규칙을 확인하는 단위 테스트(Spring 컨텍스트 없이
 * jakarta.validation.Validator로 실행)를 담당하는 클래스
 * [AI 초안] 이메일 인증 코드 확인 입력 규칙 테스트 작성
 * - MemberCreateRequestTest.java와 같은 방식(Validator 직접 생성, @BeforeAll · @AfterAll로 ValidatorFactory 관리)
 * 작성이력
 * -2026-12-15: 파일 생성 및 작성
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class EmailVerificationConfirmRequestTest {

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

    private Set<ConstraintViolation<EmailVerificationConfirmRequest>> validate(EmailVerificationConfirmRequest request) {

        return validator.validate(request);
    }

    @Test
    @DisplayName("인증 코드 - 숫자 6자리면 통과")
    void code_sixDigits_valid() {

        EmailVerificationConfirmRequest request = new EmailVerificationConfirmRequest("041035");

        assertThat(validate(request)).isEmpty();
    }

    @ParameterizedTest(name = "code = {0}")
    @NullAndEmptySource
    @DisplayName("인증 코드 - null · 빈 값이면 필수 입력 위반 문구로 실패")
    void code_nullOrBlank_rejectedWithNotBlankMessage(String code) {

        EmailVerificationConfirmRequest request = new EmailVerificationConfirmRequest(code);

        assertThat(validate(request))
                .extracting(ConstraintViolation::getMessage)
                .contains("인증 코드를 입력해 주세요.");
    }

    @ParameterizedTest(name = "code = \"{0}\"")
    @ValueSource(strings = {"abc", "12345", "1234567", "12a456", " 041035"})
    @DisplayName("인증 코드 - 숫자 6자리 형식이 아니면 형식 위반 문구로 실패")
    void code_notSixDigits_rejectedWithPatternMessage(String code) {

        EmailVerificationConfirmRequest request = new EmailVerificationConfirmRequest(code);

        assertThat(validate(request))
                .extracting(ConstraintViolation::getMessage)
                .contains("인증 코드는 숫자 6자리로 입력해 주세요.");
    }
}
