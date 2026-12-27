package com.sparta.springdeliverymini.entity;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import com.sparta.springdeliverymini.exception.ErrorCode;
import com.sparta.springdeliverymini.exception.InvalidPaymentStatusException;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "payments")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Payment extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // 주문 1건에 결제 1건. order_id UNIQUE가 동시 결제를 막는다
    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_id", nullable = false, unique = true)
    private Order order;

    @Column(nullable = false)
    private long amount;

    // 결제 시점의 수수료율을 남겨 설정이 바뀌어도 계산 근거를 알 수 있게 한다
    @Column(nullable = false, precision = 5, scale = 4)
    private BigDecimal feeRate;

    @Column(nullable = false)
    private long feeAmount;

    // 결제 금액에서 수수료를 뺀 값
    @Column(nullable = false)
    private long settlementAmount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PaymentMethod paymentMethod;

    // 결제가 승인된 시각. 저장된 시각인 createdAt과 의미가 다르다
    @Column(nullable = false)
    private LocalDateTime paidAt;

    // 취소나 환불로 상태가 바뀌어도 금액 필드는 바꾸지 않는다
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PaymentStatus status;

    // CANCELLED일 때만 있다
    private LocalDateTime cancelledAt;

    // 전액 환불이 끝난 시각. 정산 차감은 환불 1건마다의 PaymentRefund.refundedAt을 기준으로 한다
    private LocalDateTime refundedAt;

    // 누적 환불액. 0보다 크고 결제 금액보다 작으면 PARTIALLY_REFUNDED
    @Column(nullable = false)
    private long refundedAmount;

    // 토스를 거친 결제만 있고 모의 결제는 모두 null.
    // pgApprovedAt은 토스 승인 시각이다. 승인을 늦게 확인하면 이미 집계한 날짜로 들어갈 수 있어 정산에는 paidAt을 쓴다
    @Enumerated(EnumType.STRING)
    @Column(length = 20, updatable = false)
    private PgProvider pgProvider;

    @Column(length = 200, updatable = false)
    private String pgPaymentKey;

    @Column(length = 64, updatable = false)
    private String pgOrderId;

    @Column(updatable = false)
    private LocalDateTime pgApprovedAt;

    // 수수료와 정산액을 여기서 계산해 세 금액이 항상 맞게 한다
    public Payment(Order order, long amount, BigDecimal feeRate, PaymentMethod paymentMethod, LocalDateTime paidAt) {
        PaymentFee fee = PaymentFee.calculate(amount, feeRate);
        this.order = order;
        this.amount = amount;
        this.feeRate = fee.rate();
        this.feeAmount = fee.feeAmount();
        this.settlementAmount = fee.settlementAmount();
        this.paymentMethod = paymentMethod;
        this.paidAt = paidAt;
        this.status = PaymentStatus.COMPLETED;
    }

    // 주문 총액과 토스 승인 금액이 같은지는 PaymentService가 먼저 확인한다
    public static Payment approvedByGateway(Order order, long amount, BigDecimal feeRate, PaymentMethod paymentMethod,
                                            LocalDateTime paidAt, PgProvider provider, String paymentKey,
                                            String pgOrderId, LocalDateTime approvedAt) {
        if (provider == null || paymentKey == null || paymentKey.isBlank()
                || pgOrderId == null || pgOrderId.isBlank() || approvedAt == null) {
            throw new IllegalArgumentException("PG 결제에는 공급자·결제 키·주문번호·승인 시각이 모두 필요합니다.");
        }
        Payment payment = new Payment(order, amount, feeRate, paymentMethod, paidAt);
        payment.pgProvider = provider;
        payment.pgPaymentKey = paymentKey;
        payment.pgOrderId = pgOrderId;
        payment.pgApprovedAt = approvedAt;
        return payment;
    }

    public boolean isGatewayPayment() {
        return pgProvider != null;
    }

    // 배달 전 취소. 주문이 취소할 수 있는 상태인지는 Order.cancel()이 판단한다
    public void cancel(LocalDateTime cancelledAt) {
        if (cancelledAt == null) {
            throw new IllegalArgumentException("취소 시각이 필요합니다.");
        }
        if (status != PaymentStatus.COMPLETED) {
            throw new InvalidPaymentStatusException(alreadyClosedCode(),
                    "완료된 결제만 취소할 수 있습니다. 현재 상태: " + status);
        }
        this.status = PaymentStatus.CANCELLED;
        this.cancelledAt = cancelledAt;
    }

    // 남은 금액을 모두 환불한다
    public PaymentRefund refund(LocalDateTime refundedAt, User refundedBy) {
        return refund(refundableAmount(), "전액 환불", refundedAt, refundedBy);
    }

    // 원래 결제 금액은 바꾸지 않고 환불 1건을 PaymentRefund로 남긴다.
    // 동시 환불이 남은 금액을 넘지 않도록 결제 행을 잠그고 불러야 한다
    public PaymentRefund refund(long refundAmount, String reason, LocalDateTime refundedAt, User refundedBy) {
        // 누가 환불했는지 모르는 환불은 만들지 않는다
        if (refundedBy == null) {
            throw new IllegalArgumentException("환불을 처리한 관리자가 필요합니다.");
        }
        if (refundedAt == null) {
            throw new IllegalArgumentException("환불 시각이 필요합니다.");
        }
        if (status != PaymentStatus.COMPLETED && status != PaymentStatus.PARTIALLY_REFUNDED) {
            throw new InvalidPaymentStatusException(alreadyClosedCode(),
                    "완료된 결제만 환불할 수 있습니다. 현재 상태: " + status);
        }
        if (order.getStatus() != OrderStatus.DELIVERY_COMPLETED) {
            throw new InvalidPaymentStatusException(ErrorCode.PAYMENT_NOT_REFUNDABLE,
                    "배달완료된 주문의 결제만 환불할 수 있습니다. 배달 전 주문은 주문 취소를 이용하세요.");
        }
        if (refundedAt.isBefore(order.getDeliveredAt())) {
            throw new IllegalArgumentException("환불 시각은 배달완료 시각보다 앞설 수 없습니다.");
        }
        // 서비스가 먼저 400으로 거르고, 여기서는 마지막으로 확인한다
        PaymentFee portion = PaymentFee.refundPortion(amount, feeRate, refundedAmount, refundAmount);
        this.refundedAmount += refundAmount;
        if (this.refundedAmount == amount) {
            this.status = PaymentStatus.REFUNDED;
            this.refundedAt = refundedAt;
        } else {
            this.status = PaymentStatus.PARTIALLY_REFUNDED;
        }
        return new PaymentRefund(this, refundAmount, portion.feeAmount(), portion.settlementAmount(), reason,
                refundedAt, refundedBy);
    }

    // 배달 전 결제는 환불이 아니라 주문 취소로 처리한다
    public boolean isRefundable() {
        return (status == PaymentStatus.COMPLETED || status == PaymentStatus.PARTIALLY_REFUNDED)
                && order.getStatus() == OrderStatus.DELIVERY_COMPLETED;
    }

    public long refundableAmount() {
        return amount - refundedAmount;
    }

    // 중복 요청으로 안내할 수 있게 구분한다
    private ErrorCode alreadyClosedCode() {
        return status == PaymentStatus.REFUNDED ? ErrorCode.PAYMENT_ALREADY_REFUNDED : ErrorCode.PAYMENT_ALREADY_CANCELLED;
    }
}
