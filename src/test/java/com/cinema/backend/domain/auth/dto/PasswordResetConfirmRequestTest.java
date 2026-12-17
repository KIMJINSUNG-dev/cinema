/***
 * PasswordResetConfirmRequest.java의 입력값 검증 규칙을 확인하는 단위 테스트(Spring 컨텍스트 없이
 * jakarta.validation.Validator로 실행)를 담당하는 클래스
 * [AI 초안] 비밀번호 재설정 확인 입력 규칙 테스트 작성
 * - 이메일 · 비밀번호 검증 규칙 · 문구는 MemberCreateRequest.java(D-60)와 같음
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

class PasswordResetConfirmRequestTest {

    // 각 필드 검증을 분리해서 확인하기 위한 기본값(검증 대상 필드가 아닌 나머지 필드는 이 값을 사용)
    private static final String VALID_EMAIL = "test@test.com";
    private static final String VALID_CODE = "123456";
    private static final String VALID_PASSWORD = "abcd1234";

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

    private Set<ConstraintViolation<PasswordResetConfirmRequest>> validate(PasswordResetConfirmRequest request) {

        return validator.validate(request);
    }

    // ===== 이메일 - 실패 =====

    @Test
    @DisplayName("이메일 - 빈 값이면 필수 입력 위반 메시지로 실패")
    void email_blank_rejectedWithNotBlankMessage() {

        PasswordResetConfirmRequest request = new PasswordResetConfirmRequest("", VALID_CODE, VALID_PASSWORD);

        assertThat(validate(request))
                .extracting(ConstraintViolation::getMessage)
                .contains("이메일을 입력해 주세요.");
    }

    @Test
    @DisplayName("이메일 - 형식이 틀리면 형식 위반 메시지로 실패")
    void email_malformed_rejectedWithEmailMessage() {

        PasswordResetConfirmRequest request =
                new PasswordResetConfirmRequest("invalid-email", VALID_CODE, VALID_PASSWORD);

        assertThat(validate(request))
                .extracting(ConstraintViolation::getMessage)
                .contains("이메일 형식이 올바르지 않습니다.");
    }

    @Test
    @DisplayName("이메일 - 101자면 길이 위반 메시지로 실패")
    void email_length101_rejectedWithSizeMessage() {

        String email = "a".repeat(92) + "@test.com";
        assertThat(email).hasSize(101);

        PasswordResetConfirmRequest request = new PasswordResetConfirmRequest(email, VALID_CODE, VALID_PASSWORD);

        assertThat(validate(request))
                .extracting(ConstraintViolation::getMessage)
                .contains("이메일은 100자 이하로 입력해 주세요.");
    }

    // ===== 인증 코드 - 통과 =====

    @Test
    @DisplayName("인증 코드 - 숫자 6자리면 통과")
    void code_sixDigits_valid() {

        PasswordResetConfirmRequest request = new PasswordResetConfirmRequest(VALID_EMAIL, "654321", VALID_PASSWORD);

        assertThat(validate(request)).isEmpty();
    }

    // ===== 인증 코드 - 실패 =====

    @Test
    @DisplayName("인증 코드 - 빈 값이면 필수 입력 위반 메시지로 실패")
    void code_blank_rejectedWithNotBlankMessage() {

        PasswordResetConfirmRequest request = new PasswordResetConfirmRequest(VALID_EMAIL, "", VALID_PASSWORD);

        assertThat(validate(request))
                .extracting(ConstraintViolation::getMessage)
                .contains("인증 코드를 입력해 주세요.");
    }

    @Test
    @DisplayName("인증 코드 - 5자리(길이 미달)면 형식 위반 메시지로 실패")
    void code_length5_rejectedWithPatternMessage() {

        PasswordResetConfirmRequest request = new PasswordResetConfirmRequest(VALID_EMAIL, "12345", VALID_PASSWORD);

        assertThat(validate(request))
                .extracting(ConstraintViolation::getMessage)
                .contains("인증 코드는 숫자 6자리로 입력해 주세요.");
    }

    @Test
    @DisplayName("인증 코드 - 7자리(길이 초과)면 형식 위반 메시지로 실패")
    void code_length7_rejectedWithPatternMessage() {

        PasswordResetConfirmRequest request = new PasswordResetConfirmRequest(VALID_EMAIL, "1234567", VALID_PASSWORD);

        assertThat(validate(request))
                .extracting(ConstraintViolation::getMessage)
                .contains("인증 코드는 숫자 6자리로 입력해 주세요.");
    }

    @Test
    @DisplayName("인증 코드 - 숫자가 아닌 문자가 섞이면 형식 위반 메시지로 실패")
    void code_containsNonDigit_rejectedWithPatternMessage() {

        PasswordResetConfirmRequest request = new PasswordResetConfirmRequest(VALID_EMAIL, "12345a", VALID_PASSWORD);

        assertThat(validate(request))
                .extracting(ConstraintViolation::getMessage)
                .contains("인증 코드는 숫자 6자리로 입력해 주세요.");
    }

    // ===== 새 비밀번호 - 통과 =====

    @Test
    @DisplayName("새 비밀번호 - 영문 + 숫자(2종류)면 통과")
    void newPassword_lettersAndDigits_valid() {

        PasswordResetConfirmRequest request =
                new PasswordResetConfirmRequest(VALID_EMAIL, VALID_CODE, "abcd1234");

        assertThat(validate(request)).isEmpty();
    }

    @Test
    @DisplayName("새 비밀번호 - 영문 + 특수문자(2종류)면 통과")
    void newPassword_lettersAndSpecialChars_valid() {

        PasswordResetConfirmRequest request =
                new PasswordResetConfirmRequest(VALID_EMAIL, VALID_CODE, "abcd!@#$");

        assertThat(validate(request)).isEmpty();
    }

    @Test
    @DisplayName("새 비밀번호 - 숫자 + 특수문자(2종류)면 통과")
    void newPassword_digitsAndSpecialChars_valid() {

        PasswordResetConfirmRequest request =
                new PasswordResetConfirmRequest(VALID_EMAIL, VALID_CODE, "1234!@#$");

        assertThat(validate(request)).isEmpty();
    }

    @Test
    @DisplayName("새 비밀번호 - 정확히 8자(최소 길이)면 통과")
    void newPassword_exactly8Chars_valid() {

        String password = "aB3$aB3$";
        assertThat(password).hasSize(8);

        PasswordResetConfirmRequest request = new PasswordResetConfirmRequest(VALID_EMAIL, VALID_CODE, password);

        assertThat(validate(request)).isEmpty();
    }

    @Test
    @DisplayName("새 비밀번호 - 정확히 64자(최대 길이)면 통과")
    void newPassword_exactly64Chars_valid() {

        String password = "a1".repeat(32);
        assertThat(password).hasSize(64);

        PasswordResetConfirmRequest request = new PasswordResetConfirmRequest(VALID_EMAIL, VALID_CODE, password);

        assertThat(validate(request)).isEmpty();
    }

    // ===== 새 비밀번호 - 실패 =====

    @Test
    @DisplayName("새 비밀번호 - 7자는 길이 위반 메시지로 실패")
    void newPassword_length7_rejectedWithSizeMessage() {

        String password = "ab12!@#";
        assertThat(password).hasSize(7);

        PasswordResetConfirmRequest request = new PasswordResetConfirmRequest(VALID_EMAIL, VALID_CODE, password);

        assertThat(validate(request))
                .extracting(ConstraintViolation::getMessage)
                .contains("비밀번호는 8 ~ 64자로 입력해 주세요.");
    }

    @Test
    @DisplayName("새 비밀번호 - 65자는 길이 위반 메시지로 실패")
    void newPassword_length65_rejectedWithSizeMessage() {

        String password = "a1".repeat(32) + "a";
        assertThat(password).hasSize(65);

        PasswordResetConfirmRequest request = new PasswordResetConfirmRequest(VALID_EMAIL, VALID_CODE, password);

        assertThat(validate(request))
                .extracting(ConstraintViolation::getMessage)
                .contains("비밀번호는 8 ~ 64자로 입력해 주세요.");
    }

    @Test
    @DisplayName("새 비밀번호 - 영문만 쓰면 2종류 조합 위반 메시지로 실패")
    void newPassword_lettersOnly_rejectedWithCompositionMessage() {

        PasswordResetConfirmRequest request =
                new PasswordResetConfirmRequest(VALID_EMAIL, VALID_CODE, "abcdefgh");

        assertThat(validate(request))
                .extracting(ConstraintViolation::getMessage)
                .contains("비밀번호는 영문, 숫자, 특수문자 중 2종류 이상을 섞어 주세요.");
    }

    @Test
    @DisplayName("새 비밀번호 - 숫자만 쓰면 2종류 조합 위반 메시지로 실패")
    void newPassword_digitsOnly_rejectedWithCompositionMessage() {

        PasswordResetConfirmRequest request =
                new PasswordResetConfirmRequest(VALID_EMAIL, VALID_CODE, "12345678");

        assertThat(validate(request))
                .extracting(ConstraintViolation::getMessage)
                .contains("비밀번호는 영문, 숫자, 특수문자 중 2종류 이상을 섞어 주세요.");
    }

    @Test
    @DisplayName("새 비밀번호 - 특수문자만 쓰면 2종류 조합 위반 메시지로 실패")
    void newPassword_specialCharsOnly_rejectedWithCompositionMessage() {

        PasswordResetConfirmRequest request =
                new PasswordResetConfirmRequest(VALID_EMAIL, VALID_CODE, "!@#$%^&*");

        assertThat(validate(request))
                .extracting(ConstraintViolation::getMessage)
                .contains("비밀번호는 영문, 숫자, 특수문자 중 2종류 이상을 섞어 주세요.");
    }

    @Test
    @DisplayName("새 비밀번호 - 공백이 포함되면 허용 문자 위반 메시지로 실패")
    void newPassword_containsSpace_rejectedWithAllowedCharsMessage() {

        PasswordResetConfirmRequest request =
                new PasswordResetConfirmRequest(VALID_EMAIL, VALID_CODE, "abcd 123");

        assertThat(validate(request))
                .extracting(ConstraintViolation::getMessage)
                .contains("비밀번호는 공백 없이 영문, 숫자, 특수문자만 사용할 수 있습니다.");
    }

    @Test
    @DisplayName("새 비밀번호 - 한글이 포함되면 허용 문자 위반 메시지로 실패")
    void newPassword_containsKorean_rejectedWithAllowedCharsMessage() {

        PasswordResetConfirmRequest request =
                new PasswordResetConfirmRequest(VALID_EMAIL, VALID_CODE, "test한글12");

        assertThat(validate(request))
                .extracting(ConstraintViolation::getMessage)
                .contains("비밀번호는 공백 없이 영문, 숫자, 특수문자만 사용할 수 있습니다.");
    }

    @Test
    @DisplayName("새 비밀번호 - 빈 값이면 필수 입력 위반 메시지로 실패")
    void newPassword_blank_rejectedWithNotBlankMessage() {

        PasswordResetConfirmRequest request = new PasswordResetConfirmRequest(VALID_EMAIL, VALID_CODE, "");

        // 빈 문자열은 @NotBlank 외에 @Size, 조합 @Pattern도 함께 위반되므로(길이 0, 2종류 조합 불만족)
        // 여러 위반 메시지 중 @NotBlank 메시지가 포함되는지만 확인한다.
        assertThat(validate(request))
                .extracting(ConstraintViolation::getMessage)
                .contains("비밀번호를 입력해 주세요.");
    }
}
