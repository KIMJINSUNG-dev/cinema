/***
 * PasswordResetRequest.java의 입력값 검증 규칙을 확인하는 단위 테스트(Spring 컨텍스트 없이
 * jakarta.validation.Validator로 실행)를 담당하는 클래스
 * [AI 초안] 비밀번호 재설정 코드 요청 입력 규칙 테스트 작성
 * - 검증 규칙 · 문구는 MemberCreateRequest.java(D-60)의 이메일 규칙과 같음
 * 작성이력
 * -2026-12-17: 파일 생성 및 작성
 ***/
package com.cinema.backend.domain.auth.dto;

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

class PasswordResetRequestTest {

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

    private Set<ConstraintViolation<PasswordResetRequest>> validate(PasswordResetRequest request) {

        return validator.validate(request);
    }

    // ===== 이메일 - 통과 =====

    @Test
    @DisplayName("이메일 - 올바른 형식이면 통과")
    void email_valid_passes() {

        PasswordResetRequest request = new PasswordResetRequest("test@test.com");

        assertThat(validate(request)).isEmpty();
    }

    // ===== 이메일 - 실패 =====

    @Test
    @DisplayName("이메일 - 빈 값이면 필수 입력 위반 메시지로 실패")
    void email_blank_rejectedWithNotBlankMessage() {

        PasswordResetRequest request = new PasswordResetRequest("");

        assertThat(validate(request))
                .extracting(ConstraintViolation::getMessage)
                .contains("이메일을 입력해 주세요.");
    }

    @Test
    @DisplayName("이메일 - 형식이 틀리면 형식 위반 메시지로 실패")
    void email_malformed_rejectedWithEmailMessage() {

        PasswordResetRequest request = new PasswordResetRequest("invalid-email");

        assertThat(validate(request))
                .extracting(ConstraintViolation::getMessage)
                .contains("이메일 형식이 올바르지 않습니다.");
    }

    @Test
    @DisplayName("이메일 - 101자면 길이 위반 메시지로 실패")
    void email_length101_rejectedWithSizeMessage() {

        String email = "a".repeat(92) + "@test.com";
        assertThat(email).hasSize(101);

        PasswordResetRequest request = new PasswordResetRequest(email);

        assertThat(validate(request))
                .extracting(ConstraintViolation::getMessage)
                .contains("이메일은 100자 이하로 입력해 주세요.");
    }
}
