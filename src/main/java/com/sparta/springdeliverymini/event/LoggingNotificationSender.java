package com.sparta.springdeliverymini.event;

import com.sparta.springdeliverymini.entity.Notification;
import lombok.extern.slf4j.Slf4j;

// 기본 발송기. 외부로 보내지 않고 로그만 남긴다
@Slf4j
public class LoggingNotificationSender implements NotificationSender {

    @Override
    public void send(Notification notification) {
        log.info("알림 발송 notificationId={}, recipientUserId={}, type={}, orderId={}, message={}",
                notification.getId(), notification.getRecipientUserId(), notification.getEventType(),
                notification.getOrderId(), notification.getMessage());
    }
}
