package com.sparta.springdeliverymini.event;

import com.sparta.springdeliverymini.entity.OutboxEventType;

import java.time.LocalDateTime;
import java.util.UUID;

// Kafka 메시지 본문. 발생 시점의 값이라 Consumer는 DB를 다시 조회하지 않는다.
//
// - paymentId: 배달완료 이벤트는 null
// - amount: 결제 금액. 환불은 이번에 환불한 금액, 배달완료는 주문 총액
// - reason: 거절 사유. 거절이 아니거나 V27 이전에 쌓인 메시지는 null
//
// 필드를 바꿀 때는 이미 쌓인 메시지도 읽을 수 있는지 확인해야 한다.
public record DeliveryEventMessage(
        UUID eventId,
        OutboxEventType eventType,
        Long orderId,
        Long paymentId,
        Long storeId,
        Long customerId,
        Long ownerId,
        long amount,
        LocalDateTime occurredAt,
        String reason
) {

    // 필수 값이 빠진 메시지는 재시도해도 같으므로 바로 DLT로 보낸다
    void validate() {
        if (eventId == null || eventType == null || orderId == null || storeId == null
                || customerId == null || ownerId == null || occurredAt == null) {
            throw new InvalidEventMessageException("필수 값이 없는 이벤트입니다: eventId=" + eventId);
        }
    }
}
