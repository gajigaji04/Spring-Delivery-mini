package com.sparta.springdeliverymini.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties(prefix = "outbox")
public record OutboxProperties(String topic, Publisher publisher, Consumer consumer) {

    public OutboxProperties {
        if (topic == null || topic.isBlank()) {
            throw new IllegalArgumentException("outbox.topic이 필요합니다.");
        }
        if (publisher == null || consumer == null) {
            throw new IllegalArgumentException("outbox.publisher, outbox.consumer 설정이 필요합니다.");
        }
    }

    // KafkaConfig가 이 이름으로 토픽을 만든다. 라이브러리의 기본 이름이 바뀌어도 영향이 없다
    public String deadLetterTopic() {
        return topic + "-dlt";
    }

    // enabled가 false여도 이벤트는 저장되고, 켜진 서버가 발행한다.
    // max-attempts번 실패하면 FAILED로 끝낸다. 재시도 간격은 initial-backoff부터 두 배씩 늘려 max-backoff까지다.
    // send-timeout은 이벤트 하나가 아니라 batch 전체를 기다리는 시간이다
    public record Publisher(boolean enabled, Duration fixedDelay, int batchSize, int maxAttempts,
                            Duration initialBackoff, Duration maxBackoff, Duration sendTimeout) {

        public Publisher {
            requirePositive("publisher.fixed-delay", fixedDelay);
            requirePositive("publisher.initial-backoff", initialBackoff);
            requirePositive("publisher.max-backoff", maxBackoff);
            requirePositive("publisher.send-timeout", sendTimeout);
            if (batchSize < 1 || maxAttempts < 1) {
                throw new IllegalArgumentException("outbox.publisher.batch-size, max-attempts는 1 이상이어야 합니다.");
            }
            if (maxBackoff.compareTo(initialBackoff) < 0) {
                throw new IllegalArgumentException("outbox.publisher.max-backoff는 initial-backoff 이상이어야 합니다.");
            }
        }

        public Duration backoff(int failureCount) {
            Duration delay = initialBackoff;
            for (int i = 1; i < failureCount && delay.compareTo(maxBackoff) < 0; i++) {
                delay = delay.multipliedBy(2);
            }
            return delay.compareTo(maxBackoff) > 0 ? maxBackoff : delay;
        }
    }

    // retry-attempts는 첫 시도를 뺀 재시도 횟수
    public record Consumer(int retryAttempts, Duration retryInterval) {

        public Consumer {
            if (retryAttempts < 0) {
                throw new IllegalArgumentException("outbox.consumer.retry-attempts는 0 이상이어야 합니다.");
            }
            requirePositive("consumer.retry-interval", retryInterval);
        }
    }

    private static void requirePositive(String name, Duration value) {
        if (value == null || value.isNegative() || value.isZero()) {
            throw new IllegalArgumentException("outbox." + name + "는 0보다 커야 합니다: " + value);
        }
    }
}
