package com.sparta.springdeliverymini.entity;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import jakarta.persistence.*;

// 환불 1건이 어느 정산에서 차감됐는지 남긴다. payment_refund_id UNIQUE라 두 번 차감되지 않는다.
// 이 기록이 없는 환불은 다음 정산이 가져가므로, 정산을 만든 뒤에 들어온 환불도 빠지지 않는다.
// 정산 기록만으로 합계를 확인할 수 있도록 금액도 함께 저장한다.
@Entity
@Table(name = "settlement_refunds")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SettlementRefund extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "settlement_id", nullable = false)
    private Settlement settlement;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "payment_refund_id", nullable = false, unique = true)
    private PaymentRefund paymentRefund;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "payment_id", nullable = false)
    private Payment payment;

    @Column(nullable = false)
    private long amount;

    @Column(nullable = false)
    private long feeAmount;

    @Column(nullable = false)
    private long settlementAmount;

    // 환불보다 이른 날짜의 정산이나 다른 매장의 정산에는 연결할 수 없다. 어기면 집계 코드의 오류다
    public SettlementRefund(Settlement settlement, PaymentRefund refund) {
        if (settlement == null || refund == null) {
            throw new IllegalArgumentException("정산과 환불이 필요합니다.");
        }
        if (!refund.getRefundedAt().isBefore(settlement.periodEnd())) {
            throw new IllegalArgumentException("환불 시각 이후 날짜의 정산에서만 차감할 수 있습니다.");
        }
        if (!sameStore(refund.getPayment().getOrder().getStore(), settlement.getStore())) {
            throw new IllegalArgumentException("같은 매장의 결제만 정산에서 차감할 수 있습니다.");
        }
        this.settlement = settlement;
        this.paymentRefund = refund;
        this.payment = refund.getPayment();
        this.amount = refund.getAmount();
        this.feeAmount = refund.getFeeAmount();
        this.settlementAmount = refund.getSettlementAmount();
    }

    // 저장 전에는 id가 없어 같은 객체인지로 비교한다
    static boolean sameStore(Store a, Store b) {
        if (a == b) {
            return true;
        }
        return a != null && b != null && a.getId() != null && a.getId().equals(b.getId());
    }
}
