package com.sparta.springdeliverymini.entity;

import com.sparta.springdeliverymini.exception.InvalidPaymentStatusException;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

// 토스 승인을 부르기 전에 먼저 커밋해 두는 기록. 응답을 못 받거나 서버가 죽어도 이 행으로 결제를 찾아 확인한다.
// 결제 기록과 보상 취소는 이 행을 잠그고 상태를 바꾸므로 둘 중 먼저 끝난 쪽만 유효하다.
// 동시 요청에도 한 행만 생기도록 PaymentAttemptRepository.insertIfAbsent로만 만든다.
@Entity
@Table(name = "payment_attempts")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PaymentAttempt extends BaseEntity {

    private static final int MAX_ERROR_LENGTH = 500;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id", nullable = false, updatable = false)
    private Order order;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20, updatable = false)
    private PgProvider pgProvider;

    @Column(nullable = false, length = 200, updatable = false)
    private String paymentKey;

    @Column(nullable = false, length = 64, updatable = false)
    private String pgOrderId;

    @Column(nullable = false, updatable = false)
    private long amount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PaymentAttemptStatus status;

    @Column(nullable = false)
    private int checkCount;

    // 다음 확인 시각. 확인 중일 때는 임대 만료 시각
    @Column(nullable = false)
    private LocalDateTime nextCheckAt;

    @Column(length = 500)
    private String lastError;

    // 처음 승인을 요청한 시각. 재시도해도 바뀌지 않는다
    @Column(nullable = false, updatable = false)
    private LocalDateTime requestedAt;

    private LocalDateTime completedAt;

    // 다시 확인을 요청했거나 닫은 관리자. 메모는 닫을 때만 있다
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "handled_by")
    private User handledBy;

    private LocalDateTime handledAt;

    @Column(length = 500)
    private String handleNote;

    public boolean isOpen() {
        return status == PaymentAttemptStatus.REQUESTED || status == PaymentAttemptStatus.UNKNOWN;
    }

    public boolean isRecorded() {
        return status == PaymentAttemptStatus.RECORDED;
    }

    public boolean isCompensated() {
        return status == PaymentAttemptStatus.COMPENSATED;
    }

    // 같은 결제 키로 승인을 다시 요청하면 REJECTED, NEEDS_REVIEW도 다시 확인한다
    public void reopen(LocalDateTime nextCheckAt) {
        if (isRecorded() || isCompensated()) {
            throw new IllegalStateException("결과가 확정된 승인 시도입니다: id=" + id + ", status=" + status);
        }
        this.status = PaymentAttemptStatus.REQUESTED;
        this.checkCount = 0;
        this.nextCheckAt = nextCheckAt;
        this.completedAt = null;
    }

    public void markRecorded(LocalDateTime now) {
        if (isCompensated()) {
            throw new IllegalStateException("이미 취소된 결제는 기록할 수 없습니다: id=" + id);
        }
        complete(PaymentAttemptStatus.RECORDED, now);
    }

    // 이미 기록된 결제는 주문 취소나 환불로만 돌려준다
    public void markCompensated(LocalDateTime now) {
        if (isRecorded()) {
            throw new IllegalStateException("이미 기록된 결제는 보상 취소할 수 없습니다: id=" + id);
        }
        complete(PaymentAttemptStatus.COMPENSATED, now);
    }

    public void markRejected(String error, LocalDateTime now) {
        requireOpen();
        complete(PaymentAttemptStatus.REJECTED, now);
        this.lastError = abbreviate(error);
    }

    public void markUnknown(String error) {
        requireOpen();
        this.status = PaymentAttemptStatus.UNKNOWN;
        this.lastError = abbreviate(error);
    }

    public void claim(LocalDateTime leaseUntil) {
        requireOpen();
        this.nextCheckAt = leaseUntil;
    }

    public void markInconclusive(String error, LocalDateTime nextCheckAt, int maxChecks) {
        requireOpen();
        this.checkCount++;
        this.lastError = abbreviate(error);
        if (this.checkCount >= maxChecks) {
            this.status = PaymentAttemptStatus.NEEDS_REVIEW;
        } else {
            this.nextCheckAt = nextCheckAt;
        }
    }

    // 금액 불일치처럼 다시 확인해도 달라지지 않는 문제
    public void markNeedsReview(String error) {
        requireOpen();
        this.checkCount++;
        this.status = PaymentAttemptStatus.NEEDS_REVIEW;
        this.lastError = abbreviate(error);
    }

    public void requestRecheck(User admin, LocalDateTime now) {
        requireNeedsReview();
        this.status = PaymentAttemptStatus.UNKNOWN;
        this.checkCount = 0;
        this.nextCheckAt = now;
        this.handledBy = admin;
        this.handledAt = now;
        this.handleNote = null;
    }

    // lastError는 근거로 남겨 둔다
    public void close(User admin, String note, LocalDateTime now) {
        requireNeedsReview();
        String trimmed = note == null ? "" : note.strip();
        if (admin == null || trimmed.isEmpty() || trimmed.length() > MAX_ERROR_LENGTH) {
            throw new IllegalArgumentException("승인 시도를 닫으려면 처리한 관리자와 처리 내용이 필요합니다.");
        }
        this.status = PaymentAttemptStatus.CLOSED;
        this.completedAt = now;
        this.handledBy = admin;
        this.handledAt = now;
        this.handleNote = trimmed;
    }

    private void requireNeedsReview() {
        if (status != PaymentAttemptStatus.NEEDS_REVIEW) {
            throw new InvalidPaymentStatusException("운영자 확인이 필요한 승인이 아닙니다. 현재 상태: " + status);
        }
    }

    private void complete(PaymentAttemptStatus status, LocalDateTime now) {
        this.status = status;
        this.completedAt = now;
        this.lastError = null;
    }

    private void requireOpen() {
        if (!isOpen()) {
            throw new IllegalStateException("확인 대기 중인 승인 시도가 아닙니다: id=" + id + ", status=" + status);
        }
    }

    private static String abbreviate(String value) {
        return value == null || value.length() <= MAX_ERROR_LENGTH ? value : value.substring(0, MAX_ERROR_LENGTH);
    }
}
