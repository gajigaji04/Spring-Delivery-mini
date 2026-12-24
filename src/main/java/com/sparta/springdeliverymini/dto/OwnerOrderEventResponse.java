package com.sparta.springdeliverymini.dto;

import com.sparta.springdeliverymini.entity.OutboxEventType;

import java.time.LocalDateTime;

// 화면은 이 값으로 토스트만 띄우고 주문 목록은 API로 다시 받는다. 그래서 이벤트가 빠지거나 순서가 바뀌어도 목록은 맞다
public record OwnerOrderEventResponse(
        Long notificationId,
        OutboxEventType type,
        Long orderId,
        Long storeId,
        long amount,
        String message,
        LocalDateTime occurredAt
) {
}
