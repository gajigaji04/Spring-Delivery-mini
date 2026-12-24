package com.sparta.springdeliverymini.entity;

import com.sparta.springdeliverymini.exception.InvalidPaymentStatusException;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

// PG 결제 승인 시도 1건 (V32) — 토스 승인을 부르기 전에 먼저 커밋해 두는 기록
//
// 왜 필요한지
// - 승인은 됐는데 응답을 못 받고 고객이 떠나거나 서버가 죽으면, 고객 돈은 나갔는데 DB에는 아무 기록이 없음
//   → 부르기 전에 남겨 두면 "결과를 모르는 승인"을 DB에서 찾아 토스에 확인할 수 있음 (service.PaymentRecoveryProcessor)
//
// 기록과 취소가 엇갈리지 않는 근거
// - 결제 기록(PaymentService)과 보상 취소(PgCancelService)는 각자 트랜잭션에서 이 행을 잠그고 상태를 바꿈
//   → 먼저 끝난 쪽만 유효: COMPENSATED면 기록할 수 없고, RECORDED면 보상 취소하지 않음
// 행 생성은 동시 요청에도 1건이 되도록 PaymentAttemptRepository.insertIfAbsent로만 함 (생성자 없음)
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

    // 복구 작업이 토스에 확인했지만 결론을 내지 못한 횟수
    @Column(nullable = false)
    private int checkCount;

    // 다음 확인 시각 / 확인 중: 임대 만료 시각 (작업자가 죽으면 이 시각 뒤 다른 작업자가 가져감)
    @Column(nullable = false)
    private LocalDateTime nextCheckAt;

    // 마지막 원인 — 토스 오류 코드·예외 종류만
    @Column(length = 500)
    private String lastError;

    // 처음 승인을 요청한 시각 — 재시도해도 바뀌지 않음 (오래된 승인인지 판단하는 기준)
    @Column(nullable = false, updatable = false)
    private LocalDateTime requestedAt;

    private LocalDateTime completedAt;

    // 마지막으로 처리한 관리자 (V34) — 다시 확인 요청 또는 닫기. 메모는 닫을 때만
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "handled_by")
    private User handledBy;

    private LocalDateTime handledAt;

    @Column(length = 500)
    private String handleNote;

    // 결과가 아직 정해지지 않아 자동 복구 대상인 상태
    public boolean isOpen() {
        return status == PaymentAttemptStatus.REQUESTED || status == PaymentAttemptStatus.UNKNOWN;
    }

    public boolean isRecorded() {
        return status == PaymentAttemptStatus.RECORDED;
    }

    public boolean isCompensated() {
        return status == PaymentAttemptStatus.COMPENSATED;
    }

    // 같은 결제 키의 승인을 다시 요청 — 끝난 것으로 봤던 REJECTED·NEEDS_REVIEW도 다시 확인 대상이 됨
    public void reopen(LocalDateTime nextCheckAt) {
        if (isRecorded() || isCompensated()) {
            throw new IllegalStateException("결과가 확정된 승인 시도입니다: id=" + id + ", status=" + status);
        }
        this.status = PaymentAttemptStatus.REQUESTED;
        this.checkCount = 0;
        this.nextCheckAt = nextCheckAt;
        this.completedAt = null;
    }

    // 결제 행과 같은 트랜잭션에서 — 이미 돌려주기로 한 결제는 기록할 수 없음
    public void markRecorded(LocalDateTime now) {
        if (isCompensated()) {
            throw new IllegalStateException("이미 취소된 결제는 기록할 수 없습니다: id=" + id);
        }
        complete(PaymentAttemptStatus.RECORDED, now);
    }

    // 보상 취소 요청과 같은 트랜잭션에서 — 이미 기록된 결제는 보상 취소할 수 없음 (주문 취소·환불로만 돌려줌)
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

    // 작업자가 이 행을 가져감 — 임대 만료 전에는 다른 작업자가 가져가지 않음
    public void claim(LocalDateTime leaseUntil) {
        requireOpen();
        this.nextCheckAt = leaseUntil;
    }

    // 확인했지만 결론을 내지 못함 — max-checks에 닿으면 운영자 확인 대상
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

    // 금액 불일치 등 재시도해도 달라지지 않는 문제 — 바로 운영자 확인 대상
    public void markNeedsReview(String error) {
        requireOpen();
        this.checkCount++;
        this.status = PaymentAttemptStatus.NEEDS_REVIEW;
        this.lastError = abbreviate(error);
    }

    // 관리자가 다시 확인 요청 — 복구 작업이 처음부터 다시 셈
    public void requestRecheck(User admin, LocalDateTime now) {
        requireNeedsReview();
        this.status = PaymentAttemptStatus.UNKNOWN;
        this.checkCount = 0;
        this.nextCheckAt = now;
        this.handledBy = admin;
        this.handledAt = now;
        this.handleNote = null;
    }

    // 관리자가 직접 처리하고 닫음 — 마지막 원인(lastError)은 근거로 남겨 둠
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
