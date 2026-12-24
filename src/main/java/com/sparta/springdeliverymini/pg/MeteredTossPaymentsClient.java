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

// 토스 호출마다 걸린 시간과 결과를 남기는 껍데기 — 메트릭 pg.requests{operation, result}
//
// 왜 껍데기인가: 승인·복구·취소·대사가 모두 TossPaymentsClient를 쓰므로 여기 한 곳이면 빠지는 호출이 없고,
// 실제 토스·가짜 PG 구현은 그대로 둘 수 있음. @Primary라 서비스는 구현 대신 항상 이 빈을 받음
//
// result를 나누는 기준 = 사람이 할 일이 다른가
//   success : 정상 응답
//   rejected: 토스가 이 결제를 명확히 거절 (카드 한도 등) — 평소에도 생기므로 알리지 않음
//   blocked : 키 오류·권한 없음·호출 한도 — 모든 결제가 막히는 설정 문제라 바로 알림
//   unknown : 시간 초과·5xx — 처리됐는지 모름. 비율이 오르면 토스 장애
@Primary
@Component
public class MeteredTossPaymentsClient implements TossPaymentsClient {

    static final String METRIC = "pg.requests";

    // 버킷을 직접 정함: 기본 백분위 버킷(약 70개)은 조합마다 시계열이 너무 많아짐. 15초 = 승인·취소 시간 초과
    private static final Duration[] BUCKETS = {Duration.ofMillis(100), Duration.ofMillis(300), Duration.ofMillis(500),
            Duration.ofSeconds(1), Duration.ofSeconds(2), Duration.ofSeconds(3), Duration.ofSeconds(5),
            Duration.ofSeconds(10), Duration.ofSeconds(15)};

    private final TossPaymentsClient delegate;
    private final MeterRegistry meterRegistry;

    // 모드에 따라 둘 중 하나만 빈으로 있음
    @Autowired
    public MeteredTossPaymentsClient(ObjectProvider<TossPaymentsHttpClient> real,
                                     ObjectProvider<FakeTossPaymentsClient> fake, MeterRegistry meterRegistry) {
        this(real.getIfAvailable() != null ? real.getObject() : fake.getObject(), meterRegistry);
    }

    MeteredTossPaymentsClient(TossPaymentsClient delegate, MeterRegistry meterRegistry) {
        this.delegate = delegate;
        this.meterRegistry = meterRegistry;
        // 처음부터 0으로 노출 → 알림 규칙(increase)이 첫 실패부터 잡음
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

    // 예외는 그대로 다시 던짐 — 결과를 어떻게 다룰지는 부르는 쪽이 정함
    private <T> T record(String operation, Supplier<T> call) {
        Timer.Sample sample = Timer.start(meterRegistry);
        String result = "unknown"; // 예상하지 못한 예외도 처리 여부를 모르는 것으로 셈
        try {
            T response = call.get();
            result = "success";
            return response;
        } catch (TossApiException e) {
            result = isBlocked(e.httpStatus()) ? "blocked" : "rejected";
            throw e;
        } finally {
            sample.stop(timer(operation, result));
        }
    }

    // 0 = 키가 없어 요청을 보내지 않음
    // 403은 넣지 않음: 토스는 카드사 거절(REJECT_CARD_COMPANY)·한도 초과도 403으로 응답
    private static boolean isBlocked(int httpStatus) {
        return httpStatus == 0 || httpStatus == 401 || httpStatus == 429;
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
