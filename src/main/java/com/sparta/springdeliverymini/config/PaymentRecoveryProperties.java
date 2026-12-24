package com.sparta.springdeliverymini.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

// application.yml의 toss.payments.recovery.* — 결과를 모르는 승인 자동 복구 (service.PaymentRecoveryProcessor, V32)
//
// - enabled: 이 인스턴스에서 주기 작업을 돌릴지 (false여도 승인 시도 기록은 남음)
// - initial-delay: 승인을 요청한 뒤 첫 확인까지. 정상 승인 요청의 상한(연결+승인+연결+조회)보다 길어야
//   아직 진행 중인 요청을 복구 작업이 건드리지 않음
// - 확인 간격 = min(initial-backoff × 2^(확인 횟수-1), max-backoff), max-checks번 확인해도 모르면 NEEDS_REVIEW
//   승인되지 않은 토스 결제는 유효 시간(문서상 인증 후 10분, 길게는 30분)이 지나야 EXPIRED가 되므로 전체 확인 기간이 그보다 길어야 함
// - record-within: 승인 요청 뒤 이 시간 안에 복구된 결제만 기록. 더 늦으면 고객이 이미 떠난 주문이라
//   뒤늦게 매장에 주문을 넣지 않고 돈을 돌려줌
// - lease: 작업자가 가져간 행을 다른 작업자가 가져가지 못하는 시간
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

    // 토스 호출 상한과 맞는지 — 어긋나면 진행 중인 승인을 건드리거나 두 작업자가 같은 행을 확인하게 됨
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
