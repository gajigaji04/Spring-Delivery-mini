package com.sparta.springdeliverymini.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

// 토스에 취소를 요청해야 하는 결제 1건. 주문 취소나 환불과 같은 트랜잭션에 저장하고 커밋된 뒤에 호출한다.
// 주문을 잠근 채 토스를 기다리지 않고, 토스만 취소되고 주문은 남는 일도 막는다.
//
// - 부분 취소를 두 번 보내면 두 번 환불된다. 결과를 모르면 토스 잔액을 먼저 조회해 balance_after 이하인지 확인한다.
// - 잔액 비교가 맞도록 같은 결제의 요청은 만든 순서대로 하나씩 처리한다.
@Entity
@Table(name = "pg_cancel_requests")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PgCancelRequest extends BaseEntity {

    // 토스 cancelReason은 최대 200자
    private static final int MAX_REASON_LENGTH = 200;
    private static final int MAX_ERROR_LENGTH = 500;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // 보상 취소는 결제 행이 없어 null
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "payment_id", updatable = false)
    private Payment payment;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20, updatable = false)
    private PgProvider pgProvider;

    @Column(nullable = false, length = 200, updatable = false)
    private String paymentKey;

    // 주문 취소와 보상 취소는 null
    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "payment_refund_id", updatable = false)
    private PaymentRefund paymentRefund;

    // 토스에 보내는 cancelAmount
    @Column(nullable = false, updatable = false)
    private long amount;

    // 취소한 뒤 토스에 남아야 할 잔액
    @Column(nullable = false, updatable = false)
    private long balanceAfter;

    @Column(nullable = false, length = 200, updatable = false)
    private String reason;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PgCancelStatus status;

    @Column(nullable = false)
    private int attempts;

    // 다음 시도 시각. 처리 중이면 임대 만료 시각이다
    @Column(nullable = false)
    private LocalDateTime nextAttemptAt;

    // 오류 코드와 예외 종류만 남긴다
    @Column(length = 500)
    private String lastError;

    @Column(nullable = false, updatable = false)
    private LocalDateTime requestedAt;

    private LocalDateTime completedAt;

    private PgCancelRequest(Payment payment, PaymentRefund paymentRefund, PgProvider pgProvider, String paymentKey,
                            long amount, long balanceAfter, String reason, LocalDateTime requestedAt) {
        if (pgProvider == null || paymentKey == null || paymentKey.isBlank() || amount <= 0 || balanceAfter < 0
                || requestedAt == null) {
            throw new IllegalArgumentException("PG 취소 요청에는 공급자·결제 키·양수 금액·0 이상 잔액·요청 시각이 필요합니다.");
        }
        this.payment = payment;
        this.paymentRefund = paymentRefund;
        this.balanceAfter = balanceAfter;
        this.pgProvider = pgProvider;
        this.paymentKey = paymentKey;
        this.amount = amount;
        this.reason = abbreviate(reason == null || reason.isBlank() ? "결제 취소" : reason, MAX_REASON_LENGTH);
        this.status = PgCancelStatus.PENDING;
        this.attempts = 0;
        this.nextAttemptAt = requestedAt;
        this.requestedAt = requestedAt;
    }

    public static PgCancelRequest forPayment(Payment payment, String reason, LocalDateTime requestedAt) {
        requireGateway(payment);
        return new PgCancelRequest(payment, null, payment.getPgProvider(), payment.getPgPaymentKey(),
                payment.getAmount(), 0, reason, requestedAt);
    }

    // 환불한 뒤 결제의 남은 금액이 토스 잔액과 같아야 한다
    public static PgCancelRequest forRefund(PaymentRefund refund, LocalDateTime requestedAt) {
        Payment payment = refund.getPayment();
        requireGateway(payment);
        return new PgCancelRequest(payment, refund, payment.getPgProvider(), payment.getPgPaymentKey(),
                refund.getAmount(), payment.refundableAmount(), refund.getReason(), requestedAt);
    }

    // 승인은 됐지만 결제를 기록하지 못했을 때. 전액 취소한다
    public static PgCancelRequest compensation(PgProvider provider, String paymentKey, long amount, String reason,
                                               LocalDateTime requestedAt) {
        return new PgCancelRequest(null, null, provider, paymentKey, amount, 0, reason, requestedAt);
    }

    private static void requireGateway(Payment payment) {
        if (payment == null || !payment.isGatewayPayment()) {
            throw new IllegalArgumentException("PG를 거친 결제만 PG 취소 요청을 만들 수 있습니다.");
        }
    }

    public void claim(LocalDateTime leaseUntil) {
        requirePending();
        this.nextAttemptAt = leaseUntil;
    }

    public void markDone(LocalDateTime completedAt) {
        requirePending();
        this.attempts++;
        this.status = PgCancelStatus.DONE;
        this.completedAt = completedAt;
        this.lastError = null;
    }

    // 다음 시도에서 토스 잔액부터 확인하므로 결과를 몰라도 다시 시도할 수 있다
    public void markFailedAttempt(String error, LocalDateTime nextAttemptAt, int maxAttempts) {
        requirePending();
        this.attempts++;
        this.lastError = abbreviate(error, MAX_ERROR_LENGTH);
        if (this.attempts >= maxAttempts) {
            this.status = PgCancelStatus.FAILED;
        } else {
            this.nextAttemptAt = nextAttemptAt;
        }
    }

    private void requirePending() {
        if (status != PgCancelStatus.PENDING) {
            throw new IllegalStateException("처리 대기 중인 PG 취소 요청이 아닙니다: id=" + id + ", status=" + status);
        }
    }

    private static String abbreviate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
