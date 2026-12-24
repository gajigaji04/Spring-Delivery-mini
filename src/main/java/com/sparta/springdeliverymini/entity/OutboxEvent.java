package com.sparta.springdeliverymini.entity;

import com.sparta.springdeliverymini.exception.InvalidOutboxEventStatusException;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import jakarta.persistence.*;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.UUID;

// 업무 데이터와 같은 트랜잭션에 저장하는 발행 대기 이벤트.
// 트랜잭션 안에서 Kafka로 바로 보내면 메시지는 갔는데 롤백되거나, 커밋했는데 메시지를 못 보낼 수 있다.
// 발행은 OutboxPublisher가 따로 하므로 Kafka 장애가 결제를 실패시키지 않는다
@Entity
@Table(name = "outbox_events")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class OutboxEvent {

    static final int MAX_ERROR_LENGTH = 500;

    // Kafka 메시지 키도 주문 id라 같은 주문의 이벤트는 같은 파티션에 들어간다
    public static final String AGGREGATE_ORDER = "ORDER";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // Consumer가 중복을 거르는 기준
    @Column(nullable = false, updatable = false, unique = true)
    private UUID eventId;

    @Column(nullable = false, updatable = false, length = 30)
    private String aggregateType;

    @Column(nullable = false, updatable = false)
    private Long aggregateId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 50)
    private OutboxEventType eventType;

    @Column(nullable = false, updatable = false, columnDefinition = "text")
    private String payload;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OutboxEventStatus status;

    @Column(nullable = false)
    private int attemptCount;

    // 다음 발행 시각. 실패하면 뒤로 밀린다
    @Column(nullable = false)
    private LocalDateTime nextAttemptAt;

    // 예외 종류와 메시지 앞부분
    @Column(length = MAX_ERROR_LENGTH)
    private String lastError;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    // PUBLISHED일 때만 있다
    private LocalDateTime publishedAt;

    private OutboxEvent(UUID eventId, OutboxEventType eventType, Long aggregateId, String payload,
                        LocalDateTime createdAt) {
        this.eventId = eventId;
        this.aggregateType = AGGREGATE_ORDER;
        this.aggregateId = aggregateId;
        this.eventType = eventType;
        this.payload = payload;
        this.status = OutboxEventStatus.PENDING;
        this.attemptCount = 0;
        this.nextAttemptAt = createdAt;
        this.createdAt = createdAt;
    }

    public static OutboxEvent pending(UUID eventId, OutboxEventType eventType, Long orderId, String payload,
                                      LocalDateTime createdAt) {
        if (eventId == null || eventType == null || orderId == null || payload == null || createdAt == null) {
            throw new IllegalArgumentException("Outbox 이벤트에 필요한 값이 없습니다.");
        }
        return new OutboxEvent(eventId, eventType, orderId, payload, createdAt);
    }

    public boolean isPending() {
        return status == OutboxEventStatus.PENDING;
    }

    public void markPublished(LocalDateTime publishedAt) {
        if (publishedAt == null) {
            throw new IllegalArgumentException("발행 시각이 필요합니다.");
        }
        requirePending();
        this.status = OutboxEventStatus.PUBLISHED;
        this.publishedAt = publishedAt;
    }

    // maxAttempts번 실패하면 FAILED로 끝낸다
    public void recordFailure(String error, LocalDateTime failedAt, int maxAttempts, Duration retryDelay) {
        if (failedAt == null || retryDelay == null || retryDelay.isNegative() || maxAttempts < 1) {
            throw new IllegalArgumentException("발행 실패 기록에 필요한 값이 올바르지 않습니다.");
        }
        requirePending();
        this.attemptCount = Math.addExact(attemptCount, 1);
        this.lastError = truncate(error);
        if (attemptCount >= maxAttempts) {
            this.status = OutboxEventStatus.FAILED;
        } else {
            this.nextAttemptAt = failedAt.plus(retryDelay);
        }
    }

    // 관리자가 재발행하면 실패 횟수를 0으로 되돌린다.
    // 이미 Kafka에 저장됐던 이벤트라면 두 번 가지만 Consumer가 eventId로 거른다
    public void republish(LocalDateTime now) {
        if (now == null) {
            throw new IllegalArgumentException("재발행 시각이 필요합니다.");
        }
        if (status != OutboxEventStatus.FAILED) {
            throw new InvalidOutboxEventStatusException(
                    "발행 실패(FAILED) 상태의 이벤트만 재발행할 수 있습니다. 현재 상태: " + status);
        }
        this.status = OutboxEventStatus.PENDING;
        this.attemptCount = 0;
        this.nextAttemptAt = now;
    }

    private void requirePending() {
        if (!isPending()) {
            throw new IllegalStateException("발행 대기(PENDING) 상태의 이벤트만 처리할 수 있습니다. 현재 상태: " + status);
        }
    }

    private static String truncate(String error) {
        if (error == null || error.isBlank()) {
            return "unknown";
        }
        return error.length() <= MAX_ERROR_LENGTH ? error : error.substring(0, MAX_ERROR_LENGTH);
    }
}
