package com.sparta.springdeliverymini.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

// payment.idempotency.*
//
// processing-ttl: 서버가 처리 중에 죽어도 이 시간이 지나면 다시 시도할 수 있다. 결제 처리 시간보다 넉넉해야 한다.
// completed-ttl: 이 시간 안에 다시 요청하면 처음 응답을 돌려준다.
@ConfigurationProperties(prefix = "payment.idempotency")
public record PaymentIdempotencyProperties(Duration processingTtl, Duration completedTtl) {

    public PaymentIdempotencyProperties {
        requirePositive("processing-ttl", processingTtl);
        requirePositive("completed-ttl", completedTtl);
        if (completedTtl.compareTo(processingTtl) < 0) {
            throw new IllegalArgumentException("payment.idempotency.completed-ttl은 processing-ttl 이상이어야 합니다.");
        }
    }

    private static void requirePositive(String name, Duration value) {
        if (value == null || value.isNegative() || value.isZero()) {
            throw new IllegalArgumentException("payment.idempotency." + name + "는 0보다 커야 합니다: " + value);
        }
    }
}
