package com.sparta.springdeliverymini.pg;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.sparta.springdeliverymini.config.TossPaymentsProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

// 토스 코어 API를 테스트 키로 호출한다. 시크릿 키는 로그와 예외 메시지에 넣지 않는다.
// 4xx 거절은 결과가 확정된 것이고, 시간 초과나 5xx는 처리됐는지 알 수 없는 것이라 예외를 나눠 던진다.
// 인증 헤더가 다른 곳으로 가지 않도록 리다이렉트는 따라가지 않는다.
@Slf4j
@Component
@ConditionalOnProperty(name = "toss.payments.mode", havingValue = "real", matchIfMissing = true)
public class TossPaymentsHttpClient implements TossPaymentsClient {

    private static final String IDEMPOTENT_REQUEST_PROCESSING = "IDEMPOTENT_REQUEST_PROCESSING";
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

    private final TossPaymentsProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public TossPaymentsHttpClient(TossPaymentsProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(properties.connectTimeout())
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        log.info("토스페이먼츠 결제: {}", properties.enabled() ? "켜짐(테스트 모드)" : "꺼짐(키 없음 — 모의 결제만)");
    }

    @Override
    public boolean enabled() {
        return properties.enabled();
    }

    @Override
    public String clientKey() {
        return properties.clientKey();
    }

    @Override
    public TossPaymentsProperties.Mode mode() {
        return TossPaymentsProperties.Mode.REAL;
    }

    // 결제창 인증 후 10분 안에 호출해야 한다
    @Override
    public TossPayment confirm(String paymentKey, String orderId, long amount, String idempotencyKey) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("paymentKey", paymentKey);
        body.put("orderId", orderId);
        body.put("amount", amount);
        return send(post("/v1/payments/confirm", body, idempotencyKey), properties.confirmTimeout(), "confirm");
    }

    @Override
    public TossPayment getPayment(String paymentKey) {
        HttpRequest.Builder request = HttpRequest.newBuilder(uri("/v1/payments/" + encode(paymentKey))).GET();
        return send(request, properties.queryTimeout(), "query");
    }

    @Override
    public TossPayment cancel(String paymentKey, String cancelReason, Long cancelAmount, String idempotencyKey) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("cancelReason", cancelReason);
        if (cancelAmount != null) {
            body.put("cancelAmount", cancelAmount);
        }
        return send(post("/v1/payments/" + encode(paymentKey) + "/cancel", body, idempotencyKey),
                properties.cancelTimeout(), "cancel");
    }

    // 시각은 오프셋 없는 한국 시간
    @Override
    public List<TossTransaction> getTransactions(LocalDateTime start, LocalDateTime end, String startingAfter,
                                                 int limit, Duration timeout) {
        String path = "/v1/transactions?startDate=" + encode(DATE_TIME.format(start))
                + "&endDate=" + encode(DATE_TIME.format(end)) + "&limit=" + limit
                + (startingAfter == null ? "" : "&startingAfter=" + encode(startingAfter));
        return List.of(send(HttpRequest.newBuilder(uri(path)).GET(), timeout, "transactions", TossTransaction[].class));
    }

    private HttpRequest.Builder post(String path, Map<String, Object> body, String idempotencyKey) {
        HttpRequest.Builder request = HttpRequest.newBuilder(uri(path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body), StandardCharsets.UTF_8));
        if (idempotencyKey != null) {
            request.header("Idempotency-Key", idempotencyKey);
        }
        return request;
    }

    private TossPayment send(HttpRequest.Builder builder, Duration timeout, String operation) {
        return send(builder, timeout, operation, TossPayment.class);
    }

    private <T> T send(HttpRequest.Builder builder, Duration timeout, String operation, Class<T> responseType) {
        if (!properties.enabled()) {
            // 요청을 보내지 않았으므로 결제되지 않은 것이 확실하다
            throw new TossApiException(0, "PG_NOT_CONFIGURED", "토스페이먼츠 키가 설정되지 않았습니다.");
        }
        HttpRequest request = builder
                // 응답 헤더를 받기까지의 상한
                .timeout(timeout)
                .header("Authorization", authorization())
                .header("Accept", "application/json")
                .build();

        HttpResponse<String> response;
        try {
            response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (HttpConnectTimeoutException e) {
            throw new TossUnknownResultException("토스페이먼츠 연결 시간 초과 operation=" + operation);
        } catch (HttpTimeoutException e) {
            throw new TossUnknownResultException("토스페이먼츠 응답 시간 초과 operation=" + operation);
        } catch (IOException e) {
            // 요청이 도착했는지 알 수 없다
            throw new TossUnknownResultException(
                    "토스페이먼츠 요청 실패 operation=" + operation + " (" + e.getClass().getSimpleName() + ")");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new TossUnknownResultException("토스페이먼츠 요청 중 인터럽트 operation=" + operation);
        }

        int status = response.statusCode();
        if (status >= 200 && status < 300) {
            try {
                return objectMapper.readValue(response.body(), responseType);
            } catch (JacksonException e) {
                throw new TossUnknownResultException("토스페이먼츠 응답 해석 실패 operation=" + operation);
            }
        }

        TossError error = parseError(response.body());
        // 409는 같은 멱등 키의 이전 요청이 아직 처리 중이라는 뜻
        if (status >= 500 || IDEMPOTENT_REQUEST_PROCESSING.equals(error.code())) {
            throw new TossUnknownResultException(
                    "토스페이먼츠 결과 불명 operation=" + operation + ", status=" + status + ", code=" + error.code());
        }
        throw new TossApiException(status, error.code(), error.message());
    }

    private TossError parseError(String body) {
        try {
            TossError error = objectMapper.readValue(body, TossError.class);
            return error.code() == null ? new TossError("UNKNOWN", null) : error;
        } catch (JacksonException | IllegalArgumentException e) {
            return new TossError("UNKNOWN", null);
        }
    }

    private URI uri(String path) {
        String base = properties.baseUrl().toString();
        return URI.create(base.endsWith("/") ? base.substring(0, base.length() - 1) + path : base + path);
    }

    private String authorization() {
        String credentials = properties.secretKey() + ":";
        return "Basic " + Base64.getEncoder().encodeToString(credentials.getBytes(StandardCharsets.UTF_8));
    }

    // 결제 키에 /나 ?가 들어와도 다른 API로 가지 않게 한다
    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record TossError(String code, String message) {
    }
}
