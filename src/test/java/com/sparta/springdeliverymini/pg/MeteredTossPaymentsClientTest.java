package com.sparta.springdeliverymini.pg;

import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

class MeteredTossPaymentsClientTest {

    private final TossPaymentsClient delegate = mock(TossPaymentsClient.class);
    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final TossPaymentsClient client = new MeteredTossPaymentsClient(delegate, registry);

    @Test
    void 성공한_호출은_응답을_그대로_돌려주고_success로_센다() {
        TossPayment payment = new TossPayment("pk", "order-1", "DONE", 1000L, 1000L, "카드", null);
        given(delegate.confirm("pk", "order-1", 1000, "key")).willReturn(payment);

        assertThat(client.confirm("pk", "order-1", 1000, "key")).isSameAs(payment);
        assertThat(timer("confirm", "success").count()).isEqualTo(1);
    }

    // 카드사 거절도 403으로 옴 → 키 문제로 세면 평소 거절마다 알림이 울림
    @ParameterizedTest
    @CsvSource({"400, rejected", "403, rejected", "404, rejected", "401, blocked", "429, blocked", "0, blocked"})
    void 거절은_고객_카드_문제와_설정_문제를_나눠_센다(int httpStatus, String result) {
        TossApiException rejection = new TossApiException(httpStatus, "CODE", null);
        given(delegate.getPayment("pk")).willThrow(rejection);

        assertThatThrownBy(() -> client.getPayment("pk")).isSameAs(rejection);
        assertThat(timer("query", result).count()).isEqualTo(1);
    }

    @Test
    void 시간_초과는_unknown으로_세고_예외를_그대로_던진다() {
        TossUnknownResultException timeout = new TossUnknownResultException("시간 초과");
        given(delegate.cancel("pk", "사유", null, "key")).willThrow(timeout);

        assertThatThrownBy(() -> client.cancel("pk", "사유", null, "key")).isSameAs(timeout);
        assertThat(timer("cancel", "unknown").count()).isEqualTo(1);
    }

    @Test
    void 호출_전에도_모든_조합이_0으로_보인다() {
        assertThat(registry.find("pg.requests").timers()).hasSize(16).allMatch(t -> t.count() == 0);
    }

    private Timer timer(String operation, String result) {
        return registry.get("pg.requests").tag("operation", operation).tag("result", result).timer();
    }
}
