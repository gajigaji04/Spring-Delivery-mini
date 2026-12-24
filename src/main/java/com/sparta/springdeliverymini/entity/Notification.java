package com.sparta.springdeliverymini.entity;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import jakarta.persistence.*;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.UUID;

// 누구에게 무엇을 알릴지 남긴 기록. 발송은 NotificationDispatcher가 따로 한다.
// 같은 이벤트로 같은 사람에게 두 번 저장되지 않도록 UNIQUE를 둔다. 회원이 지워져도 기록은 남기므로 FK는 없다
@Entity
@Table(name = "notifications",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_notifications_event_recipient", columnNames = {"event_id", "recipient_user_id"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Notification {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, updatable = false)
    private UUID eventId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 50)
    private OutboxEventType eventType;

    @Column(nullable = false, updatable = false)
    private Long recipientUserId;

    @Column(nullable = false, updatable = false)
    private Long orderId;

    @Column(nullable = false, updatable = false)
    private String message;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    static final int MAX_ERROR_LENGTH = 500;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private NotificationSendStatus sendStatus;

    @Column(nullable = false)
    private int sendAttemptCount;

    // 다음 발송 시각. 실패하면 뒤로 밀린다
    @Column(nullable = false)
    private LocalDateTime nextSendAt;

    // SENT일 때만 있다
    private LocalDateTime sentAt;

    @Column(length = MAX_ERROR_LENGTH)
    private String lastSendError;

    // 읽음 처리는 NotificationRepository.markReadIfUnread로만 한다.
    // 엔티티로 저장하면 모든 컬럼을 UPDATE해서 발송기가 동시에 바꾼 발송 상태를 덮어쓸 수 있다.
    // 발송기도 read_at을 되돌리지 않도록 저장 대상에서 뺀다
    @Column(insertable = false, updatable = false)
    private LocalDateTime readAt;

    public Notification(UUID eventId, OutboxEventType eventType, Long recipientUserId, Long orderId,
                        String message, LocalDateTime createdAt) {
        if (eventId == null || eventType == null || recipientUserId == null || orderId == null
                || message == null || message.isBlank() || createdAt == null) {
            throw new IllegalArgumentException("알림 기록에 필요한 값이 없습니다.");
        }
        this.eventId = eventId;
        this.eventType = eventType;
        this.recipientUserId = recipientUserId;
        this.orderId = orderId;
        this.message = message;
        this.createdAt = createdAt;
        this.sendStatus = NotificationSendStatus.PENDING;
        this.sendAttemptCount = 0;
        this.nextSendAt = createdAt;
    }

    public boolean isRead() {
        return readAt != null;
    }

    public boolean isRecipient(Long userId) {
        return recipientUserId.equals(userId);
    }

    public boolean isSendPending() {
        return sendStatus == NotificationSendStatus.PENDING;
    }

    public void markSent(LocalDateTime sentAt) {
        if (sentAt == null) {
            throw new IllegalArgumentException("발송 시각이 필요합니다.");
        }
        requireSendPending();
        this.sendStatus = NotificationSendStatus.SENT;
        this.sentAt = sentAt;
    }

    // maxAttempts번 실패하면 FAILED로 끝낸다
    public void recordSendFailure(String error, LocalDateTime failedAt, int maxAttempts, Duration retryDelay) {
        if (failedAt == null || retryDelay == null || retryDelay.isNegative() || maxAttempts < 1) {
            throw new IllegalArgumentException("발송 실패 기록에 필요한 값이 올바르지 않습니다.");
        }
        requireSendPending();
        this.sendAttemptCount = Math.addExact(sendAttemptCount, 1);
        this.lastSendError = error == null || error.isBlank() ? "unknown"
                : error.length() <= MAX_ERROR_LENGTH ? error : error.substring(0, MAX_ERROR_LENGTH);
        if (sendAttemptCount >= maxAttempts) {
            this.sendStatus = NotificationSendStatus.FAILED;
        } else {
            this.nextSendAt = failedAt.plus(retryDelay);
        }
    }

    private void requireSendPending() {
        if (!isSendPending()) {
            throw new IllegalStateException("발송 대기(PENDING) 상태의 알림만 처리할 수 있습니다. 현재 상태: " + sendStatus);
        }
    }
}
