/***
 * PaymentController.java에서의 요청을 객체화하는 클래스
 * 작성이력
 * -2026-12-30: 파일 생성 및 작성
 ***/
package com.cinema.backend.domain.payment.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
public class PaymentConfirmRequest {

    @NotBlank(message = "결제 키는 비워둘 수 없습니다.")
    private String paymentKey;

    @NotBlank(message = "주문번호는 비워둘 수 없습니다.")
    private String orderId;

    @NotNull(message = "결제금액은 비워둘 수 없습니다.")
    @Positive(message = "결제금액은 0보다 큰 값이어야 합니다.")
    private Integer amount;

    public PaymentConfirmRequest(String paymentKey, String orderId, Integer amount) {

        this.paymentKey = paymentKey;
        this.orderId = orderId;
        this.amount = amount;
    }
}
