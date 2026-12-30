/***
 * 프론트엔드의 API 요청에 따라 PaymentConfirmService.java의 서비스 메서드를 호출하는 컨트롤러 클래스
 * 작성이력
 * -2026-12-30: 파일 생성 및 작성
 ***/
package com.cinema.backend.domain.payment;

import com.cinema.backend.domain.payment.dto.PaymentConfirmRequest;
import com.cinema.backend.domain.reservation.dto.ReservationResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/payments")
@RequiredArgsConstructor
public class PaymentController {

    private final PaymentConfirmService paymentConfirmService;

    @PostMapping("/confirm")
    public ResponseEntity<ReservationResponse> confirmPayment(
            @RequestBody @Valid PaymentConfirmRequest request,
            @AuthenticationPrincipal String email
    ){

        ReservationResponse response = paymentConfirmService.confirm(
                email,
                request.getOrderId(),
                request.getPaymentKey(),
                request.getAmount()
        );

        return ResponseEntity.ok(response);
    }
}
