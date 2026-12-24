package com.sparta.springdeliverymini.entity;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import jakarta.persistence.*;

// 한 정산에서 다 차감하지 못한 금액을 더 뒤 날짜의 정산에서 차감한 기록. from_settlement_id UNIQUE라 한 번만 차감된다.
// 이미 지급된 정산은 고치지 않고 이 기록만 추가한다
@Entity
@Table(name = "settlement_carryovers")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SettlementCarryover extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "from_settlement_id", nullable = false, unique = true)
    private Settlement fromSettlement;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "to_settlement_id", nullable = false)
    private Settlement toSettlement;

    @Column(nullable = false)
    private long amount;

    // 어기면 집계 코드의 오류다
    public SettlementCarryover(Settlement from, Settlement to) {
        if (from == null || to == null || from == to) {
            throw new IllegalArgumentException("서로 다른 두 정산이 필요합니다.");
        }
        if (from.getCarriedOutAmount() <= 0) {
            throw new IllegalArgumentException("이월할 금액이 없는 정산입니다.");
        }
        if (!from.getSettlementDate().isBefore(to.getSettlementDate())) {
            throw new IllegalArgumentException("이월분은 더 뒤 날짜의 정산에서만 차감할 수 있습니다.");
        }
        if (!SettlementRefund.sameStore(from.getStore(), to.getStore())) {
            throw new IllegalArgumentException("같은 매장의 정산끼리만 이월할 수 있습니다.");
        }
        this.fromSettlement = from;
        this.toSettlement = to;
        this.amount = from.getCarriedOutAmount();
    }
}
