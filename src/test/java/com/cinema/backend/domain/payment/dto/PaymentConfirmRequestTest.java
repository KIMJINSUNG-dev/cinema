/***
 * PaymentConfirmRequest.java의 입력값 검증 규칙을 확인하는 단위 테스트(Spring 컨텍스트 없이
 * jakarta.validation.Validator로 실행)를 담당하는 클래스
 * [AI 초안] 7-3 ⑤ 테스트용 가짜 PG + 결제 승인 테스트 작성
 * - 검증 규칙 · 문구는 PaymentConfirmRequest.java 그대로, 테스트 구조는 RecoveryEmailConfirmRequestTest.java 참고
 * 작성이력
 * -2026-12-30: 파일 생성 및 작성
 ***/
package com.cinema.backend.domain.payment.dto;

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

class PaymentConfirmRequestTest {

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

    private Set<ConstraintViolation<PaymentConfirmRequest>> validate(PaymentConfirmRequest request) {

        return validator.validate(request);
    }

    @Test
    @DisplayName("결제 키 · 주문번호 · 금액이 모두 올바르면 통과")
    void allFieldsValid_valid() {

        PaymentConfirmRequest request = new PaymentConfirmRequest("payment-key-1", "order-1", 10000);

        assertThat(validate(request)).isEmpty();
    }

    @Test
    @DisplayName("결제 키가 빈 값이면 필수 입력 위반 메시지로 실패")
    void paymentKey_blank_rejectedWithNotBlankMessage() {

        PaymentConfirmRequest request = new PaymentConfirmRequest("", "order-1", 10000);

        assertThat(validate(request))
                .extracting(ConstraintViolation::getMessage)
                .contains("결제 키는 비워둘 수 없습니다.");
    }

    @Test
    @DisplayName("주문번호가 빈 값이면 필수 입력 위반 메시지로 실패")
    void orderId_blank_rejectedWithNotBlankMessage() {

        PaymentConfirmRequest request = new PaymentConfirmRequest("payment-key-1", "", 10000);

        assertThat(validate(request))
                .extracting(ConstraintViolation::getMessage)
                .contains("주문번호는 비워둘 수 없습니다.");
    }

    @Test
    @DisplayName("결제금액이 없으면(null) 필수 입력 위반 메시지로 실패")
    void amount_null_rejectedWithNotNullMessage() {

        PaymentConfirmRequest request = new PaymentConfirmRequest("payment-key-1", "order-1", null);

        assertThat(validate(request))
                .extracting(ConstraintViolation::getMessage)
                .contains("결제금액은 비워둘 수 없습니다.");
    }

    @Test
    @DisplayName("결제금액이 0이면 양수 위반 메시지로 실패")
    void amount_zero_rejectedWithPositiveMessage() {

        PaymentConfirmRequest request = new PaymentConfirmRequest("payment-key-1", "order-1", 0);

        assertThat(validate(request))
                .extracting(ConstraintViolation::getMessage)
                .contains("결제금액은 0보다 큰 값이어야 합니다.");
    }

    @Test
    @DisplayName("결제금액이 음수면 양수 위반 메시지로 실패")
    void amount_negative_rejectedWithPositiveMessage() {

        PaymentConfirmRequest request = new PaymentConfirmRequest("payment-key-1", "order-1", -1000);

        assertThat(validate(request))
                .extracting(ConstraintViolation::getMessage)
                .contains("결제금액은 0보다 큰 값이어야 합니다.");
    }
}
