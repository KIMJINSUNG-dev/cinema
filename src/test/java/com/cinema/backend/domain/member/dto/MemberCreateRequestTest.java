/***
 * MemberCreateRequest.java의 입력값 검증 규칙(D-60)을 확인하는 단위 테스트(Spring 컨텍스트 없이
 * jakarta.validation.Validator로 실행)를 담당하는 클래스
 * [AI 초안] 회원가입 입력 규칙(D-60) 테스트 작성
 * 작성이력
 * -2026-12-09: 파일 생성 및 작성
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

class MemberCreateRequestTest {

    // 각 필드 검증을 분리해서 확인하기 위한 기본값(검증 대상 필드가 아닌 나머지 필드는 이 값을 사용)
    private static final String VALID_EMAIL = "test@test.com";
    private static final String VALID_PASSWORD = "abcd1234";
    private static final String VALID_NICKNAME = "nick";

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

    private Set<ConstraintViolation<MemberCreateRequest>> validate(MemberCreateRequest request) {

        return validator.validate(request);
    }

    // ===== 비밀번호 - 통과 =====

    @Test
    @DisplayName("비밀번호 - 영문 + 숫자(2종류)면 통과")
    void password_lettersAndDigits_valid() {

        MemberCreateRequest request = new MemberCreateRequest(VALID_EMAIL, "abcd1234", VALID_NICKNAME);

        assertThat(validate(request)).isEmpty();
    }

    @Test
    @DisplayName("비밀번호 - 영문 + 특수문자(2종류)면 통과")
    void password_lettersAndSpecialChars_valid() {

        MemberCreateRequest request = new MemberCreateRequest(VALID_EMAIL, "abcd!@#$", VALID_NICKNAME);

        assertThat(validate(request)).isEmpty();
    }

    @Test
    @DisplayName("비밀번호 - 숫자 + 특수문자(2종류)면 통과")
    void password_digitsAndSpecialChars_valid() {

        MemberCreateRequest request = new MemberCreateRequest(VALID_EMAIL, "1234!@#$", VALID_NICKNAME);

        assertThat(validate(request)).isEmpty();
    }

    @Test
    @DisplayName("비밀번호 - 정확히 8자(최소 길이)면 통과")
    void password_exactly8Chars_valid() {

        String password = "aB3$aB3$";
        assertThat(password).hasSize(8);

        MemberCreateRequest request = new MemberCreateRequest(VALID_EMAIL, password, VALID_NICKNAME);

        assertThat(validate(request)).isEmpty();
    }

    @Test
    @DisplayName("비밀번호 - 정확히 64자(최대 길이)면 통과")
    void password_exactly64Chars_valid() {

        String password = "a1".repeat(32);
        assertThat(password).hasSize(64);

        MemberCreateRequest request = new MemberCreateRequest(VALID_EMAIL, password, VALID_NICKNAME);

        assertThat(validate(request)).isEmpty();
    }

    // ===== 비밀번호 - 실패 =====

    @Test
    @DisplayName("비밀번호 - 7자는 길이 위반 메시지로 실패")
    void password_length7_rejectedWithSizeMessage() {

        String password = "ab12!@#";
        assertThat(password).hasSize(7);

        MemberCreateRequest request = new MemberCreateRequest(VALID_EMAIL, password, VALID_NICKNAME);

        assertThat(validate(request))
                .extracting(ConstraintViolation::getMessage)
                .contains("비밀번호는 8 ~ 64자로 입력해 주세요.");
    }

    @Test
    @DisplayName("비밀번호 - 65자는 길이 위반 메시지로 실패")
    void password_length65_rejectedWithSizeMessage() {

        String password = "a1".repeat(32) + "a";
        assertThat(password).hasSize(65);

        MemberCreateRequest request = new MemberCreateRequest(VALID_EMAIL, password, VALID_NICKNAME);

        assertThat(validate(request))
                .extracting(ConstraintViolation::getMessage)
                .contains("비밀번호는 8 ~ 64자로 입력해 주세요.");
    }

    @Test
    @DisplayName("비밀번호 - 영문만 쓰면 2종류 조합 위반 메시지로 실패")
    void password_lettersOnly_rejectedWithCompositionMessage() {

        MemberCreateRequest request = new MemberCreateRequest(VALID_EMAIL, "abcdefgh", VALID_NICKNAME);

        assertThat(validate(request))
                .extracting(ConstraintViolation::getMessage)
                .contains("비밀번호는 영문, 숫자, 특수문자 중 2종류 이상을 섞어 주세요.");
    }

    @Test
    @DisplayName("비밀번호 - 숫자만 쓰면 2종류 조합 위반 메시지로 실패")
    void password_digitsOnly_rejectedWithCompositionMessage() {

        MemberCreateRequest request = new MemberCreateRequest(VALID_EMAIL, "12345678", VALID_NICKNAME);

        assertThat(validate(request))
                .extracting(ConstraintViolation::getMessage)
                .contains("비밀번호는 영문, 숫자, 특수문자 중 2종류 이상을 섞어 주세요.");
    }

    @Test
    @DisplayName("비밀번호 - 특수문자만 쓰면 2종류 조합 위반 메시지로 실패")
    void password_specialCharsOnly_rejectedWithCompositionMessage() {

        MemberCreateRequest request = new MemberCreateRequest(VALID_EMAIL, "!@#$%^&*", VALID_NICKNAME);

        assertThat(validate(request))
                .extracting(ConstraintViolation::getMessage)
                .contains("비밀번호는 영문, 숫자, 특수문자 중 2종류 이상을 섞어 주세요.");
    }

    @Test
    @DisplayName("비밀번호 - 공백이 포함되면 허용 문자 위반 메시지로 실패")
    void password_containsSpace_rejectedWithAllowedCharsMessage() {

        MemberCreateRequest request = new MemberCreateRequest(VALID_EMAIL, "abcd 123", VALID_NICKNAME);

        assertThat(validate(request))
                .extracting(ConstraintViolation::getMessage)
                .contains("비밀번호는 공백 없이 영문, 숫자, 특수문자만 사용할 수 있습니다.");
    }

    @Test
    @DisplayName("비밀번호 - 한글이 포함되면 허용 문자 위반 메시지로 실패")
    void password_containsKorean_rejectedWithAllowedCharsMessage() {

        MemberCreateRequest request = new MemberCreateRequest(VALID_EMAIL, "test한글12", VALID_NICKNAME);

        assertThat(validate(request))
                .extracting(ConstraintViolation::getMessage)
                .contains("비밀번호는 공백 없이 영문, 숫자, 특수문자만 사용할 수 있습니다.");
    }

    @Test
    @DisplayName("비밀번호 - 빈 값이면 필수 입력 위반 메시지로 실패")
    void password_blank_rejectedWithNotBlankMessage() {

        MemberCreateRequest request = new MemberCreateRequest(VALID_EMAIL, "", VALID_NICKNAME);

        // 빈 문자열은 @NotBlank 외에 @Size, 조합 @Pattern도 함께 위반되므로(길이 0, 2종류 조합 불만족)
        // 여러 위반 메시지 중 @NotBlank 메시지가 포함되는지만 확인한다.
        assertThat(validate(request))
                .extracting(ConstraintViolation::getMessage)
                .contains("비밀번호를 입력해 주세요.");
    }

    // ===== 이메일 - 실패 =====

    @Test
    @DisplayName("이메일 - 빈 값이면 필수 입력 위반 메시지로 실패")
    void email_blank_rejectedWithNotBlankMessage() {

        MemberCreateRequest request = new MemberCreateRequest("", VALID_PASSWORD, VALID_NICKNAME);

        assertThat(validate(request))
                .extracting(ConstraintViolation::getMessage)
                .contains("이메일을 입력해 주세요.");
    }

    @Test
    @DisplayName("이메일 - 형식이 틀리면 형식 위반 메시지로 실패")
    void email_malformed_rejectedWithEmailMessage() {

        MemberCreateRequest request = new MemberCreateRequest("invalid-email", VALID_PASSWORD, VALID_NICKNAME);

        assertThat(validate(request))
                .extracting(ConstraintViolation::getMessage)
                .contains("이메일 형식이 올바르지 않습니다.");
    }

    @Test
    @DisplayName("이메일 - 101자면 길이 위반 메시지로 실패")
    void email_length101_rejectedWithSizeMessage() {

        String email = "a".repeat(92) + "@test.com";
        assertThat(email).hasSize(101);

        MemberCreateRequest request = new MemberCreateRequest(email, VALID_PASSWORD, VALID_NICKNAME);

        assertThat(validate(request))
                .extracting(ConstraintViolation::getMessage)
                .contains("이메일은 100자 이하로 입력해 주세요.");
    }

    // ===== 닉네임 - 실패 =====

    @Test
    @DisplayName("닉네임 - 빈 값이면 필수 입력 위반 메시지로 실패")
    void nickname_blank_rejectedWithNotBlankMessage() {

        MemberCreateRequest request = new MemberCreateRequest(VALID_EMAIL, VALID_PASSWORD, "");

        assertThat(validate(request))
                .extracting(ConstraintViolation::getMessage)
                .contains("닉네임을 입력해 주세요.");
    }
}
