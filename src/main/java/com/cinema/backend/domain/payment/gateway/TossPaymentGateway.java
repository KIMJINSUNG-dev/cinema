/***
 * 토스페이먼츠 게이트웨이 클래스
 * 작성이력
 * -2026-12-24: 파일 생성 및 작성
 ***/
package com.cinema.backend.domain.payment.gateway;

import com.cinema.backend.domain.payment.Payment;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Base64;
import java.util.Optional;

@Component
public class TossPaymentGateway implements PaymentGateway {

    private final RestClient restClient;

    private static final String NOT_FOUND_PAYMENT = "NOT_FOUND_PAYMENT";

    public TossPaymentGateway(
            RestClient.Builder builder,
            @Value("${cinema.payment.toss.base-url}") String baseUrl,
            @Value("${cinema.payment.toss.secret-key}") String secretKey,
            @Value("${cinema.payment.toss.connect-timeout-seconds}") long connectionTimeoutSeconds,
            @Value("${cinema.payment.toss.read-timeout-seconds}") long readTimeoutSeconds
    ) {

        if (secretKey == null || secretKey.isBlank()) {

            throw new IllegalStateException("토스페이먼츠 시크릿 키가 설정되어 있지 않습니다.");
        }

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(connectionTimeoutSeconds));
        factory.setReadTimeout(Duration.ofSeconds(readTimeoutSeconds));

        String encoded = Base64.getEncoder()
                .encodeToString((secretKey + ":").getBytes(StandardCharsets.UTF_8));

        this.restClient = builder
                .baseUrl(baseUrl)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Basic " + encoded)
                .requestFactory(factory)
                .build();
    }

    private PgPaymentResult readPayment(
            RestClient.RequestHeadersSpec.ConvertibleClientHttpResponse response
    ) throws IOException {

        if (response.getStatusCode().is2xxSuccessful()) {

            return toResult(response.bodyTo(TossPaymentResponse.class));
        }

        if (response.getStatusCode().is4xxClientError()) {

            throw toRejected(response.bodyTo(TossErrorResponse.class), response.getStatusCode());
        }

        throw PaymentGatewayException.unknown(
                "토스페이먼츠 서버 오류: " + response.getStatusCode(),
                null
        );
    }

    @Override
    public PgPaymentResult confirm(String paymentKey, String orderId, int amount) {

        try {

            return restClient.post()
                    .uri("/v1/payments/confirm")
                    .body(new TossConfirmRequest(paymentKey, orderId, amount))
                    .exchange((request, response) ->
                            readPayment(response)
                    );
        } catch (ResourceAccessException e) {

            throw PaymentGatewayException.unknown("토스페이먼츠 승인 응답 없음", e);
        }
    }

    @Override
    public PgPaymentResult cancel(String paymentKey, String cancelReason, String idempotencyKey) {

        try {

            return restClient.post()
                    .uri("/v1/payments/{paymentKey}/cancel", paymentKey)
                    .header("Idempotency-Key", idempotencyKey)
                    .body(new TossCancelRequest(cancelReason))
                    .exchange((request, response) ->
                            readPayment(response)
                    );
        } catch (ResourceAccessException e) {

            throw PaymentGatewayException.unknown("토스페이먼츠 취소 응답 없음", e);
        }
    }

    @Override
    public Optional<PgPaymentResult> findByOrderId(String orderId) {

        try {

            return restClient.get()
                    .uri("/v1/payments/orders/{orderId}", orderId)
                    .exchange((request, response) -> {

                        if (response.getStatusCode().value() == 404) {

                            TossErrorResponse error = response.bodyTo(TossErrorResponse.class);

                            if (error != null && NOT_FOUND_PAYMENT.equals(error.code())) {

                                return Optional.empty();
                            }

                            throw toRejected(error, response.getStatusCode());
                        }

                        return Optional.of(readPayment(response));
                    });
        } catch (ResourceAccessException e) {

            throw PaymentGatewayException.unknown("토스페이먼츠 조회 응답 없음", e);
        }
    }

    @Override
    public Payment.Provider provider() {

        return Payment.Provider.TOSS;
    }

    // 요청 record
    private record TossConfirmRequest(
            String paymentKey,
            String orderId,
            int amount
    ) {}
    private record TossCancelRequest(
            String cancelReason
    ) {}

    // 응답 record
    @JsonIgnoreProperties(ignoreUnknown = true)
    private record TossPaymentResponse(
            String paymentKey,
            String orderId,
            String status,
            int totalAmount,
            OffsetDateTime approvedAt
    ) {}
    @JsonIgnoreProperties(ignoreUnknown = true)
    private record TossErrorResponse(
            String code,
            String message
    ) {}

    private PgPaymentResult toResult(TossPaymentResponse response) {

        PgPaymentStatus status = switch (response.status()) {

            case "DONE" -> PgPaymentStatus.APPROVED;
            case "CANCELED", "PARTIAL_CANCELED" -> PgPaymentStatus.CANCELED;
            case "READY", "IN_PROGRESS", "WAITING_FOR_DEPOSIT" -> PgPaymentStatus.NOT_APPROVED;
            case "ABORTED", "EXPIRED" -> PgPaymentStatus.FAILED;
            default -> throw PaymentGatewayException.unknown(
                    "알 수 없는 토스페이먼츠 결제 상태: " + response.status(),
                    null
            );
        };

        PgPaymentResult result = new PgPaymentResult(
                response.paymentKey(),
                response.orderId(),
                status,
                response.totalAmount(),
                response.approvedAt() != null
                        ? response.approvedAt().atZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime()
                        : null
        );

        return result;
    }

    private PaymentGatewayException toRejected(TossErrorResponse error, HttpStatusCode status) {

        String errorCode = error != null ? error.code() : null;
        String errorMsg = error != null && error.message() != null
                ? error.message()
                : "토스페이먼츠 요청 거절: " + status;

        return PaymentGatewayException.rejected(errorCode, errorMsg);
    }
}
