package com.sparta.springdeliverymini.entity;

// maxAttempts번 실패하면 FAILED로 끝나고 자동으로 다시 보내지 않는다.
// SKIPPED는 발송 기능이 생기기 전의 기록이라 보내지 않는다
public enum NotificationSendStatus {
    PENDING, SENT, FAILED, SKIPPED
}
