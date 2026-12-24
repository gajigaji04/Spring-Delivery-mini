package com.sparta.springdeliverymini.dto;

import com.sparta.springdeliverymini.entity.OutboxEvent;
import com.sparta.springdeliverymini.entity.OutboxEventStatus;
import com.sparta.springdeliverymini.entity.OutboxEventType;

import java.time.LocalDateTime;
import java.util.UUID;

// 실패 원인을 확인하고 재발행할지 판단하는 데 필요한 값만 준다. 주문 내용이 담긴 payload는 넣지 않는다
public record OutboxEventResponse(
        Long id,
        UUID eventId,
        OutboxEventType eventType,
        String aggregateType,
        Long aggregateId,
        OutboxEventStatus status,
        int attemptCount,
        String lastError,
        LocalDateTime nextAttemptAt,
        LocalDateTime createdAt,
        LocalDateTime publishedAt
) {
    public static OutboxEventResponse from(OutboxEvent event) {
        return new OutboxEventResponse(
                event.getId(),
                event.getEventId(),
                event.getEventType(),
                event.getAggregateType(),
                event.getAggregateId(),
                event.getStatus(),
                event.getAttemptCount(),
                event.getLastError(),
                event.getNextAttemptAt(),
                event.getCreatedAt(),
                event.getPublishedAt()
        );
    }
}
