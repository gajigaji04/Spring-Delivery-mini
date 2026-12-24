package com.sparta.springdeliverymini.dto;

import com.sparta.springdeliverymini.entity.Notification;
import com.sparta.springdeliverymini.entity.NotificationSendStatus;
import com.sparta.springdeliverymini.entity.OutboxEventType;

import java.time.LocalDateTime;

// 안 읽었으면 readAt은 null
public record NotificationResponse(
        Long id,
        OutboxEventType eventType,
        Long orderId,
        String message,
        LocalDateTime createdAt,
        NotificationSendStatus sendStatus,
        LocalDateTime sentAt,
        boolean read,
        LocalDateTime readAt
) {
    public static NotificationResponse from(Notification notification) {
        return new NotificationResponse(
                notification.getId(),
                notification.getEventType(),
                notification.getOrderId(),
                notification.getMessage(),
                notification.getCreatedAt(),
                notification.getSendStatus(),
                notification.getSentAt(),
                notification.isRead(),
                notification.getReadAt()
        );
    }
}
