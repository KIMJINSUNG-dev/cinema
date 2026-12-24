/***
 * TossPaymentGateway의 요청 · 응답 변환을 검증하는 단위 테스트(Spring 컨텍스트 없이 실행)
 * [AI 초안] 7-2 토스페이먼츠 PG 구현체 단위 테스트 작성
 * JDK 내장 HttpServer로 가짜 토스페이먼츠 서버를 띄우고, TossPaymentGateway를 생성자로 직접 생성해 검증함
 * (PaymentTest.java와 같이 Spring 컨텍스트 · DB 없이 실행)
 * 작성이력
 * -2026-12-24: 파일 생성 및 작성
 ***/
package com.cinema.backend.domain.payment.gateway;

import com.cinema.backend.domain.payment.Payment;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TossPaymentGatewayTest {

    private static final String SECRET_KEY = "test_sk_dummy";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private HttpServer server;
    private int port;
    private RecordedRequest recordedRequest;
    private FakeResponse fakeResponse;

    @BeforeEach
    void setUp() throws IOException {

        server = HttpServer.create(new InetSocketAddress(0), 0);
        server.createContext("/", this::handle);
        server.start();
        port = server.getAddress().getPort();

        fakeResponse = new FakeResponse(200, "{}", 0);
    }

    @AfterEach
    void tearDown() {

        server.stop(0);
    }

    // 요청을 기록하고, 테스트별로 지정한 fakeResponse를 지연 후 응답하는 핸들러
    private void handle(HttpExchange exchange) throws IOException {

        byte[] requestBody = exchange.getRequestBody().readAllBytes();

        recordedRequest = new RecordedRequest(
                exchange.getRequestMethod(),
                exchange.getRequestURI().getPath(),
                exchange.getRequestHeaders().getFirst("Authorization"),
                exchange.getRequestHeaders().getFirst("Idempotency-Key"),
                new String(requestBody, StandardCharsets.UTF_8)
        );

        if (fakeResponse.delayMillis() > 0) {

            try {

                Thread.sleep(fakeResponse.delayMillis());
            } catch (InterruptedException e) {

                Thread.currentThread().interrupt();
            }
        }

        byte[] responseBytes = fakeResponse.body().getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(fakeResponse.status(), responseBytes.length == 0 ? -1 : responseBytes.length);

        if (responseBytes.length > 0) {

            try (OutputStream os = exchange.getResponseBody()) {

                os.write(responseBytes);
            }
        } else {

            exchange.getResponseBody().close();
        }
    }

    private TossPaymentGateway gateway(long readTimeoutSeconds) {

        return new TossPaymentGateway(
                RestClient.builder(),
                "http://localhost:" + port,
                SECRET_KEY,
                1,
                readTimeoutSeconds
        );
    }

    private String json(Map<String, Object> fields) {

        return MAPPER.writeValueAsString(fields);
    }

    private String doneResponse(String paymentKey, String orderId, int totalAmount) {

        return json(Map.of(
                "paymentKey", paymentKey,
                "orderId", orderId,
                "status", "DONE",
                "totalAmount", totalAmount
        ));
    }

    private record RecordedRequest(
            String method,
            String path,
            String authorization,
            String idempotencyKey,
            String body
    ) {}

    private record FakeResponse(
            int status,
            String body,
            long delayMillis
    ) {}

    // ----- (a) 생성 -----

    @Test
    @DisplayName("생성 - 시크릿 키가 null이면 거부")
    void constructor_nullSecretKey_rejected() {

        assertThatThrownBy(() ->
                new TossPaymentGateway(RestClient.builder(), "http://localhost:" + port, null, 1, 1))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("토스페이먼츠 시크릿 키가 설정되어 있지 않습니다.");
    }

    @Test
    @DisplayName("생성 - 시크릿 키가 공백이면 거부")
    void constructor_blankSecretKey_rejected() {

        assertThatThrownBy(() ->
                new TossPaymentGateway(RestClient.builder(), "http://localhost:" + port, "   ", 1, 1))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("토스페이먼츠 시크릿 키가 설정되어 있지 않습니다.");
    }

    @Test
    @DisplayName("provider - TOSS를 반환한다")
    void provider_returnsToss() {

        assertThat(gateway(3).provider()).isEqualTo(Payment.Provider.TOSS);
    }

    // ----- (b) 요청 모양 -----

    @Test
    @DisplayName("confirm - POST /v1/payments/confirm으로 Basic 인증 · paymentKey · orderId · amount를 담아 요청한다")
    void confirm_sendsExpectedRequest() {

        fakeResponse = new FakeResponse(200, doneResponse("pay_1", "order_1", 15000), 0);

        gateway(3).confirm("pay_key_1", "order_id_1", 15000);

        assertThat(recordedRequest.method()).isEqualTo("POST");
        assertThat(recordedRequest.path()).isEqualTo("/v1/payments/confirm");
        assertThat(recordedRequest.authorization()).isEqualTo(expectedAuthorizationHeader());
        assertThat(recordedRequest.body()).contains("\"paymentKey\":\"pay_key_1\"");
        assertThat(recordedRequest.body()).contains("\"orderId\":\"order_id_1\"");
        assertThat(recordedRequest.body()).contains("\"amount\":15000");
    }

    @Test
    @DisplayName("cancel - POST /v1/payments/{paymentKey}/cancel으로 Idempotency-Key 헤더 · cancelReason 본문을 담아 요청한다")
    void cancel_sendsExpectedRequest() {

        fakeResponse = new FakeResponse(200, doneResponse("pay_key_1", "order_id_1", 15000), 0);

        gateway(3).cancel("pay_key_1", "단순 변심", "idem-key-123");

        assertThat(recordedRequest.method()).isEqualTo("POST");
        assertThat(recordedRequest.path()).isEqualTo("/v1/payments/pay_key_1/cancel");
        assertThat(recordedRequest.authorization()).isEqualTo(expectedAuthorizationHeader());
        assertThat(recordedRequest.idempotencyKey()).isEqualTo("idem-key-123");
        assertThat(recordedRequest.body()).contains("\"cancelReason\":\"단순 변심\"");
    }

    @Test
    @DisplayName("findByOrderId - GET /v1/payments/orders/{orderId}로 Basic 인증을 담아 요청한다")
    void findByOrderId_sendsExpectedRequest() {

        fakeResponse = new FakeResponse(200, doneResponse("pay_1", "order_id_1", 10000), 0);

        gateway(3).findByOrderId("order_id_1");

        assertThat(recordedRequest.method()).isEqualTo("GET");
        assertThat(recordedRequest.path()).isEqualTo("/v1/payments/orders/order_id_1");
        assertThat(recordedRequest.authorization()).isEqualTo(expectedAuthorizationHeader());
    }

    private String expectedAuthorizationHeader() {

        return "Basic " + Base64.getEncoder()
                .encodeToString((SECRET_KEY + ":").getBytes(StandardCharsets.UTF_8));
    }

    // ----- (c) 성공 응답 번역 -----

    @ParameterizedTest(name = "confirm - 토스 상태 {0} → PgPaymentStatus.{1}")
    @DisplayName("confirm - 토스 상태 문자열을 PgPaymentStatus로 번역한다")
    @CsvSource({
            "DONE, APPROVED",
            "CANCELED, CANCELED",
            "PARTIAL_CANCELED, CANCELED",
            "READY, NOT_APPROVED",
            "IN_PROGRESS, NOT_APPROVED",
            "WAITING_FOR_DEPOSIT, NOT_APPROVED",
            "ABORTED, FAILED",
            "EXPIRED, FAILED"
    })
    void confirm_translatesTossStatusToPgPaymentStatus(String tossStatus, PgPaymentStatus expected) {

        fakeResponse = new FakeResponse(200, json(Map.of(
                "paymentKey", "pay_1",
                "orderId", "order_1",
                "status", tossStatus,
                "totalAmount", 10000
        )), 0);

        PgPaymentResult result = gateway(3).confirm("pay_1", "order_1", 10000);

        assertThat(result.status()).isEqualTo(expected);
    }

    @Test
    @DisplayName("confirm - 처음 보는 상태 문자열이면 UNKNOWN 예외를 던진다")
    void confirm_unknownStatus_throwsUnknownException() {

        fakeResponse = new FakeResponse(200, json(Map.of(
                "paymentKey", "pay_1",
                "orderId", "order_1",
                "status", "NOT_A_REAL_STATUS",
                "totalAmount", 10000
        )), 0);

        assertThatThrownBy(() -> gateway(3).confirm("pay_1", "order_1", 10000))
                .isInstanceOf(PaymentGatewayException.class)
                .satisfies(e -> assertThat(((PaymentGatewayException) e).getType())
                        .isEqualTo(PaymentGatewayException.Type.UNKNOWN));
    }

    @Test
    @DisplayName("confirm - approvedAt이 있으면 같은 순간을 서버 기본 시간대의 LocalDateTime으로 변환한다")
    void confirm_approvedAtPresent_convertsToLocalDateTime() {

        fakeResponse = new FakeResponse(200, json(Map.of(
                "paymentKey", "pay_1",
                "orderId", "order_1",
                "status", "DONE",
                "totalAmount", 10000,
                "approvedAt", "2026-12-24T15:00:00+09:00"
        )), 0);

        PgPaymentResult result = gateway(3).confirm("pay_1", "order_1", 10000);

        LocalDateTime expected = OffsetDateTime.parse("2026-12-24T15:00:00+09:00")
                .atZoneSameInstant(ZoneId.systemDefault())
                .toLocalDateTime();
        assertThat(result.approvedAt()).isEqualTo(expected);
    }

    @Test
    @DisplayName("confirm - approvedAt이 다른 오프셋으로 와도 같은 순간이면 같은 LocalDateTime으로 변환한다")
    void confirm_approvedAtWithDifferentOffset_convertsToSameInstantLocalDateTime() {

        fakeResponse = new FakeResponse(200, json(Map.of(
                "paymentKey", "pay_1",
                "orderId", "order_1",
                "status", "DONE",
                "totalAmount", 10000,
                "approvedAt", "2026-12-24T06:00:00Z"
        )), 0);

        PgPaymentResult result = gateway(3).confirm("pay_1", "order_1", 10000);

        LocalDateTime expected = OffsetDateTime.parse("2026-12-24T15:00:00+09:00")
                .atZoneSameInstant(ZoneId.systemDefault())
                .toLocalDateTime();
        assertThat(result.approvedAt()).isEqualTo(expected);
    }

    @Test
    @DisplayName("confirm - approvedAt이 없으면 결과의 approvedAt은 null이다(NPE 없음)")
    void confirm_approvedAtMissing_isNull() {

        fakeResponse = new FakeResponse(200, json(Map.of(
                "paymentKey", "pay_1",
                "orderId", "order_1",
                "status", "DONE",
                "totalAmount", 10000
        )), 0);

        PgPaymentResult result = gateway(3).confirm("pay_1", "order_1", 10000);

        assertThat(result.approvedAt()).isNull();
    }

    @Test
    @DisplayName("confirm - 선언하지 않은 필드가 섞여 있어도 변환에 성공한다")
    void confirm_extraUnknownFields_stillConverts() {

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("paymentKey", "pay_1");
        body.put("orderId", "order_1");
        body.put("status", "DONE");
        body.put("totalAmount", 10000);
        body.put("method", "카드");
        body.put("requestedAt", "2026-12-24T14:59:00+09:00");
        body.put("card", Map.of("number", "1234", "issuerCode", "11"));
        body.put("receipt", Map.of("url", "https://example.com"));

        fakeResponse = new FakeResponse(200, json(body), 0);

        PgPaymentResult result = gateway(3).confirm("pay_1", "order_1", 10000);

        assertThat(result.paymentKey()).isEqualTo("pay_1");
        assertThat(result.orderId()).isEqualTo("order_1");
        assertThat(result.totalAmount()).isEqualTo(10000);
    }

    @Test
    @DisplayName("confirm - 응답의 paymentKey · orderId · totalAmount가 그대로 결과로 옮겨진다")
    void confirm_passesThroughPaymentKeyOrderIdAndTotalAmount() {

        fakeResponse = new FakeResponse(200, doneResponse("response_pay_key", "response_order_id", 99999), 0);

        PgPaymentResult result = gateway(3).confirm("req_pay_key", "req_order_id", 10000);

        assertThat(result.paymentKey()).isEqualTo("response_pay_key");
        assertThat(result.orderId()).isEqualTo("response_order_id");
        assertThat(result.totalAmount()).isEqualTo(99999);
    }

    // ----- (d) 실패 응답 -----

    @Test
    @DisplayName("confirm - 4xx + code · message 본문이면 REJECTED이고, pgErrorCode · 메시지가 본문 값이다")
    void confirm_4xxWithBody_rejectedWithBodyValues() {

        fakeResponse = new FakeResponse(400, json(Map.of(
                "code", "INVALID_REQUEST",
                "message", "유효하지 않은 요청입니다."
        )), 0);

        assertThatThrownBy(() -> gateway(3).confirm("pay_1", "order_1", 10000))
                .isInstanceOf(PaymentGatewayException.class)
                .satisfies(e -> {

                    PaymentGatewayException ex = (PaymentGatewayException) e;
                    assertThat(ex.getType()).isEqualTo(PaymentGatewayException.Type.REJECTED);
                    assertThat(ex.getPgErrorCode()).isEqualTo("INVALID_REQUEST");
                    assertThat(ex.getMessage()).isEqualTo("유효하지 않은 요청입니다.");
                });
    }

    @Test
    @DisplayName("confirm - 4xx + 빈 본문이면 REJECTED이고, pgErrorCode는 null · 메시지는 기본 문구로 시작한다(NPE 없음)")
    void confirm_4xxEmptyBody_rejectedWithDefaultMessage() {

        fakeResponse = new FakeResponse(400, "", 0);

        assertThatThrownBy(() -> gateway(3).confirm("pay_1", "order_1", 10000))
                .isInstanceOf(PaymentGatewayException.class)
                .satisfies(e -> {

                    PaymentGatewayException ex = (PaymentGatewayException) e;
                    assertThat(ex.getType()).isEqualTo(PaymentGatewayException.Type.REJECTED);
                    assertThat(ex.getPgErrorCode()).isNull();
                    assertThat(ex.getMessage()).startsWith("토스페이먼츠 요청 거절: ");
                });
    }

    @Test
    @DisplayName("confirm - 5xx면 UNKNOWN이다")
    void confirm_5xx_unknown() {

        fakeResponse = new FakeResponse(500, "{}", 0);

        assertThatThrownBy(() -> gateway(3).confirm("pay_1", "order_1", 10000))
                .isInstanceOf(PaymentGatewayException.class)
                .satisfies(e -> assertThat(((PaymentGatewayException) e).getType())
                        .isEqualTo(PaymentGatewayException.Type.UNKNOWN));
    }

    @Test
    @DisplayName("confirm - 응답이 응답 제한 시간보다 늦으면 UNKNOWN이고 원인(cause)이 있다")
    void confirm_responseTimeout_unknownWithCause() {

        fakeResponse = new FakeResponse(200, doneResponse("pay_1", "order_1", 10000), 2000);

        assertThatThrownBy(() -> gateway(1).confirm("pay_1", "order_1", 10000))
                .isInstanceOf(PaymentGatewayException.class)
                .satisfies(e -> {

                    PaymentGatewayException ex = (PaymentGatewayException) e;
                    assertThat(ex.getType()).isEqualTo(PaymentGatewayException.Type.UNKNOWN);
                    assertThat(ex.getCause()).isNotNull();
                });
    }

    @Test
    @DisplayName("findByOrderId - 404 + code NOT_FOUND_PAYMENT면 빈 Optional이다")
    void findByOrderId_404NotFoundPayment_returnsEmptyOptional() {

        fakeResponse = new FakeResponse(404, json(Map.of(
                "code", "NOT_FOUND_PAYMENT",
                "message", "존재하지 않는 결제입니다."
        )), 0);

        Optional<PgPaymentResult> result = gateway(3).findByOrderId("order_1");

        assertThat(result).isEmpty();
    }

    @Test
    @DisplayName("findByOrderId - 404 + 다른 code면 REJECTED이다")
    void findByOrderId_404OtherCode_rejected() {

        fakeResponse = new FakeResponse(404, json(Map.of(
                "code", "SOME_OTHER_CODE",
                "message", "다른 오류입니다."
        )), 0);

        assertThatThrownBy(() -> gateway(3).findByOrderId("order_1"))
                .isInstanceOf(PaymentGatewayException.class)
                .satisfies(e -> assertThat(((PaymentGatewayException) e).getType())
                        .isEqualTo(PaymentGatewayException.Type.REJECTED));
    }

    @Test
    @DisplayName("findByOrderId - 200이면 결과가 담긴 Optional이다")
    void findByOrderId_200_returnsOptionalWithResult() {

        fakeResponse = new FakeResponse(200, doneResponse("pay_1", "order_1", 10000), 0);

        Optional<PgPaymentResult> result = gateway(3).findByOrderId("order_1");

        assertThat(result).isPresent();
        assertThat(result.get().status()).isEqualTo(PgPaymentStatus.APPROVED);
    }
}
