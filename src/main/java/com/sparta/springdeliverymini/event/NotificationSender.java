package com.sparta.springdeliverymini.event;

import com.sparta.springdeliverymini.entity.Notification;

// 알림을 보내는 채널. 실패하면 예외를 던져 NotificationDispatcher가 재시도하게 한다.
// 같은 알림이 두 번 올 수 있으므로 중복은 notification id로 구분한다
public interface NotificationSender {

    void send(Notification notification);
}
