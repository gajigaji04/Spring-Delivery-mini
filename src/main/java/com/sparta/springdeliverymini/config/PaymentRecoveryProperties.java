package com.sparta.springdeliverymini.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

// toss.payments.recovery.*
//
// initial-delay: 첫 확인까지의 시간. 진행 중인 승인을 건드리지 않도록 정상 승인의 최대 시간보다 길어야 한다.
// max-checks: 이만큼 확인해도 모르면 NEEDS_REVIEW. 토스 결제는 최대 30분 뒤 만료되므로 전체 확인 기간이 그보다 길어야 한다.
// record-within: 이보다 늦게 확인된 승인은 주문으로 넣지 않고 돌려준다.
// lease: 가져간 행을 다른 작업자가 가져가지 못하는 시간
@ConfigurationProperties(prefix = "toss.payments.recovery")
public record PaymentRecoveryProperties(boolean enabled, Duration fixedDelay, int batchSize, Duration initialDelay,
                                        int maxChecks, Duration initialBackoff, Duration maxBackoff,
                                        Duration recordWithin, Duration lease) {

    public PaymentRecoveryProperties {
        requirePositive("fixed-delay", fixedDelay);
        requirePositive("initial-delay", initialDelay);
        requirePositive("initial-backoff", initialBackoff);
        requirePositive("max-backoff", maxBackoff);
        requirePositive("record-within", recordWithin);
        requirePositive("lease", lease);
        if (batchSize < 1 || maxChecks < 1) {
            throw new IllegalArgumentException("toss.payments.recovery.batch-size, max-checks는 1 이상이어야 합니다.");
        }
    }

    // 어긋나면 진행 중인 승인을 건드리거나 두 작업자가 같은 행을 확인하게 된다
    public void validateAgainst(TossPaymentsProperties toss) {
        Duration query = toss.connectTimeout().plus(toss.queryTimeout());
        Duration confirm = toss.connectTimeout().plus(toss.confirmTimeout()).plus(query);
        if (initialDelay.compareTo(confirm) <= 0) {
            throw new IllegalArgumentException(
                    "toss.payments.recovery.initial-delay는 승인 요청 상한(" + confirm + ")보다 길어야 합니다.");
        }
        if (lease.compareTo(query.multipliedBy(batchSize)) <= 0) {
            throw new IllegalArgumentException(
                    "toss.payments.recovery.lease는 조회 상한 × batch-size보다 길어야 합니다.");
        }
    }

    public Duration backoff(int checks) {
        int exponent = Math.max(0, Math.min(checks - 1, 20));
        Duration delay = initialBackoff.multipliedBy(1L << exponent);
        return delay.compareTo(maxBackoff) > 0 ? maxBackoff : delay;
    }

    private static void requirePositive(String name, Duration value) {
        if (value == null || value.isNegative() || value.isZero()) {
            throw new IllegalArgumentException("toss.payments.recovery." + name + "는 0보다 커야 합니다: " + value);
        }
    }
}
