package com.sparta.springdeliverymini.pg;

import com.sparta.springdeliverymini.config.TossPaymentsProperties;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.function.Supplier;

// 토스 호출 시간과 결과를 pg.requests 메트릭으로 남긴다. @Primary라 서비스는 항상 이 빈을 받는다.
// rejected(카드 한도 등)는 평소에도 생기고, blocked(키 오류·호출 한도)와 unknown(시간 초과·5xx)은 알림 대상이다.
@Primary
@Component
public class MeteredTossPaymentsClient implements TossPaymentsClient {

    static final String METRIC = "pg.requests";

    // 기본 버킷은 약 70개라 태그 조합마다 시계열이 너무 많아진다
    private static final Duration[] BUCKETS = {Duration.ofMillis(100), Duration.ofMillis(300), Duration.ofMillis(500),
            Duration.ofSeconds(1), Duration.ofSeconds(2), Duration.ofSeconds(3), Duration.ofSeconds(5),
            Duration.ofSeconds(10), Duration.ofSeconds(15)};

    private final TossPaymentsClient delegate;
    private final MeterRegistry meterRegistry;

    @Autowired
    public MeteredTossPaymentsClient(ObjectProvider<TossPaymentsHttpClient> real,
                                     ObjectProvider<FakeTossPaymentsClient> fake, MeterRegistry meterRegistry) {
        this(real.getIfAvailable() != null ? real.getObject() : fake.getObject(), meterRegistry);
    }

    MeteredTossPaymentsClient(TossPaymentsClient delegate, MeterRegistry meterRegistry) {
        this.delegate = delegate;
        this.meterRegistry = meterRegistry;
        // 0으로 먼저 등록해야 알림 규칙의 increase()가 첫 실패부터 잡는다
        for (String operation : List.of("confirm", "query", "cancel", "transactions")) {
            for (String result : List.of("success", "rejected", "blocked", "unknown")) {
                timer(operation, result);
            }
        }
    }

    @Override
    public boolean enabled() {
        return delegate.enabled();
    }

    @Override
    public String clientKey() {
        return delegate.clientKey();
    }

    @Override
    public TossPaymentsProperties.Mode mode() {
        return delegate.mode();
    }

    @Override
    public TossPayment confirm(String paymentKey, String orderId, long amount, String idempotencyKey) {
        return record("confirm", () -> delegate.confirm(paymentKey, orderId, amount, idempotencyKey));
    }

    @Override
    public TossPayment getPayment(String paymentKey) {
        return record("query", () -> delegate.getPayment(paymentKey));
    }

    @Override
    public TossPayment cancel(String paymentKey, String cancelReason, Long cancelAmount, String idempotencyKey) {
        return record("cancel", () -> delegate.cancel(paymentKey, cancelReason, cancelAmount, idempotencyKey));
    }

    @Override
    public List<TossTransaction> getTransactions(LocalDateTime start, LocalDateTime end, String startingAfter,
                                                 int limit, Duration timeout) {
        return record("transactions", () -> delegate.getTransactions(start, end, startingAfter, limit, timeout));
    }

    private <T> T record(String operation, Supplier<T> call) {
        Timer.Sample sample = Timer.start(meterRegistry);
        String result = "unknown";
        try {
            T response = call.get();
            result = "success";
            return response;
        } catch (TossApiException e) {
            result = e.isBlocked() ? "blocked" : "rejected";
            throw e;
        } finally {
            sample.stop(timer(operation, result));
        }
    }

    private Timer timer(String operation, String result) {
        return Timer.builder(METRIC)
                .description("토스 호출 시간과 결과")
                .tag("operation", operation)
                .tag("result", result)
                .serviceLevelObjectives(BUCKETS)
                .register(meterRegistry);
    }
}
