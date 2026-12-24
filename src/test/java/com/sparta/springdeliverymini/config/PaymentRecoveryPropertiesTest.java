package com.sparta.springdeliverymini.config;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// 승인 복구 설정 검증 (V32)
class PaymentRecoveryPropertiesTest {

    // 연결 3초 + 승인 15초 + 연결 3초 + 조회 5초 = 26초
    private static final TossPaymentsProperties TOSS = new TossPaymentsProperties(null, null, null,
            Duration.ofSeconds(3), Duration.ofSeconds(15), Duration.ofSeconds(5), Duration.ofSeconds(15),
            new TossPaymentsProperties.Cancel(true, Duration.ofSeconds(10), 20, 10, Duration.ofSeconds(10),
                    Duration.ofMinutes(10), Duration.ofMinutes(1)), null);

    private static PaymentRecoveryProperties properties(Duration initialDelay, Duration lease) {
        return new PaymentRecoveryProperties(true, Duration.ofSeconds(30), 20, initialDelay, 12,
                Duration.ofSeconds(30), Duration.ofMinutes(10), Duration.ofMinutes(30), lease);
    }

    @Test
    void 기본_설정은_토스_호출_상한과_맞는다() {
        assertThatCode(() -> properties(Duration.ofMinutes(1), Duration.ofMinutes(5)).validateAgainst(TOSS))
                .doesNotThrowAnyException();
    }

    @Test
    void 첫_확인이_진행_중인_승인보다_빠르면_기동을_막는다() {
        assertThatThrownBy(() -> properties(Duration.ofSeconds(26), Duration.ofMinutes(5)).validateAgainst(TOSS))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("initial-delay");
    }

    @Test
    void 임대가_한_묶음의_조회_상한보다_짧으면_기동을_막는다() {
        assertThatThrownBy(() -> properties(Duration.ofMinutes(1), Duration.ofSeconds(160)).validateAgainst(TOSS))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("lease");
    }

    @Test
    void 전체_확인_기간은_토스의_미승인_결제_만료_30분보다_길다() {
        PaymentRecoveryProperties properties = properties(Duration.ofMinutes(1), Duration.ofMinutes(5));
        Duration total = properties.initialDelay();
        for (int checks = 1; checks < properties.maxChecks(); checks++) {
            total = total.plus(properties.backoff(checks));
        }
        assertThat(total).isGreaterThan(Duration.ofMinutes(40));
    }
}
