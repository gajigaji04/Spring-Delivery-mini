package com.sparta.springdeliverymini.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

// retention.*
//
// batch-size, max-batches-per-run: 한 번에 많이 지워 트랜잭션이 길어지거나 정리가 끝없이 이어지지 않게 한다.
// outbox-published: 발행이 끝난 이벤트만 지운다. PENDING과 FAILED는 남긴다.
// consumed-events: 같은 메시지가 다시 올 수 있는 기간(토픽과 DLT 보관 기간)보다 길어야 한다.
// payment-idempotency-keys: 지난 뒤 같은 키로 다시 와도 이미 결제된 주문이라 409로 끝난다.
// refresh-tokens: 만료된 뒤부터 센다.
@ConfigurationProperties(prefix = "retention")
public record RetentionProperties(boolean enabled, Duration fixedDelay, int batchSize, int maxBatchesPerRun,
                                  Duration outboxPublished, Duration consumedEvents,
                                  Duration paymentIdempotencyKeys, Duration refreshTokens) {

    public RetentionProperties {
        requirePositive("fixed-delay", fixedDelay);
        requirePositive("outbox-published", outboxPublished);
        requirePositive("consumed-events", consumedEvents);
        requirePositive("payment-idempotency-keys", paymentIdempotencyKeys);
        requirePositive("refresh-tokens", refreshTokens);
        if (batchSize < 1 || maxBatchesPerRun < 1) {
            throw new IllegalArgumentException("retention.batch-size, max-batches-per-run은 1 이상이어야 합니다.");
        }
    }

    private static void requirePositive(String name, Duration value) {
        if (value == null || value.isNegative() || value.isZero()) {
            throw new IllegalArgumentException("retention." + name + "는 0보다 커야 합니다: " + value);
        }
    }
}
