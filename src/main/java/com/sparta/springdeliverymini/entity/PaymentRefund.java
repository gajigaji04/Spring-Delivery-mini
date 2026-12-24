package com.sparta.springdeliverymini.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

// 환불 1건. 결제 하나에 여러 건일 수 있고 정산은 이 행 단위로 차감한다. 만든 뒤 바꾸지 않는다.
// 정산에서 차감됐는지는 settlement_refunds로 확인한다
@Entity
@Table(name = "payment_refunds")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PaymentRefund extends BaseEntity {

    private static final int MAX_REASON_LENGTH = 200;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "payment_id", nullable = false, updatable = false)
    private Payment payment;

    @Column(nullable = false, updatable = false)
    private long amount;

    // 함께 취소되는 수수료
    @Column(nullable = false, updatable = false)
    private long feeAmount;

    // 매장 정산에서 차감할 금액 (amount - feeAmount)
    @Column(nullable = false, updatable = false)
    private long settlementAmount;

    @Column(nullable = false, length = 200, updatable = false)
    private String reason;

    // 이 시각 이후 처음 집계되는 정산에서 차감한다
    @Column(nullable = false, updatable = false)
    private LocalDateTime refundedAt;

    // V29 이전 환불은 null
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "refunded_by", updatable = false)
    private User refundedBy;

    PaymentRefund(Payment payment, long amount, long feeAmount, long settlementAmount, String reason,
                  LocalDateTime refundedAt, User refundedBy) {
        if (payment == null || refundedAt == null || refundedBy == null) {
            throw new IllegalArgumentException("환불에는 결제, 환불 시각, 처리한 관리자가 필요합니다.");
        }
        if (amount <= 0 || feeAmount < 0 || settlementAmount < 0 || feeAmount + settlementAmount != amount) {
            throw new IllegalArgumentException("환불 금액이 올바르지 않습니다: " + amount + " = " + feeAmount + " + "
                    + settlementAmount);
        }
        String trimmed = reason == null ? "" : reason.strip();
        this.payment = payment;
        this.amount = amount;
        this.feeAmount = feeAmount;
        this.settlementAmount = settlementAmount;
        this.reason = trimmed.isEmpty() ? "환불" : trimmed.substring(0, Math.min(trimmed.length(), MAX_REASON_LENGTH));
        this.refundedAt = refundedAt;
        this.refundedBy = refundedBy;
    }
}
