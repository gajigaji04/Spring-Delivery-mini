package com.sparta.springdeliverymini.entity;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import com.sparta.springdeliverymini.exception.InvalidSettlementStatusException;
import jakarta.persistence.*;

import java.time.LocalDate;
import java.time.LocalDateTime;

// 매장 1곳의 하루치 정산. (store_id, settlement_date) UNIQUE라 같은 날 정산은 한 건만 생긴다.
// PENDING, CONFIRMED, PAID 순으로만 바뀌고 금액은 집계한 뒤 바꾸지 않는다. 나중에 생긴 환불은 다음 정산에서 차감한다.
//
// 차감 전 금액 = 판매 정산액 - 환불 정산액 - 이월받은 금액
// 0 이상이면 그대로 지급하고, 음수면 지급액은 0, 모자란 만큼 다음 정산으로 이월한다.
@Entity
@Table(name = "settlements",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_settlements_store_date", columnNames = {"store_id", "settlement_date"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Settlement extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "store_id", nullable = false)
    private Store store;

    // 배달완료 시각(Asia/Seoul)의 날짜
    @Column(nullable = false)
    private LocalDate settlementDate;

    // 판매
    @Column(nullable = false)
    private int paymentCount;

    @Column(nullable = false)
    private long totalAmount;

    @Column(nullable = false)
    private long totalFee;

    // totalAmount - totalFee
    @Column(nullable = false)
    private long salesSettlementAmount;

    // 이 정산에서 차감한 환불
    @Column(nullable = false)
    private int refundCount;

    @Column(nullable = false)
    private long refundAmount;

    @Column(nullable = false)
    private long refundFee;

    // refundAmount - refundFee
    @Column(nullable = false)
    private long refundSettlementAmount;

    // 이전 정산에서 넘어와 이번에 차감한 금액
    @Column(nullable = false)
    private long carriedInAmount;

    // 다 차감하지 못해 다음 정산으로 넘기는 금액. 0보다 크면 지급액은 0
    @Column(nullable = false)
    private long carriedOutAmount;

    // 실제 지급액
    @Column(nullable = false)
    private long settlementAmount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private SettlementStatus status;

    // 관리자가 확정한 시각
    private LocalDateTime confirmedAt;

    // PAID일 때만 있다
    private LocalDateTime paidAt;

    private Settlement(Store store, LocalDate settlementDate, SettlementTotals sales, SettlementTotals refunds,
                       long carriedInAmount) {
        this.store = store;
        this.settlementDate = settlementDate;
        this.paymentCount = sales.paymentCount();
        this.totalAmount = sales.totalAmount();
        this.totalFee = sales.totalFee();
        this.salesSettlementAmount = sales.settlementAmount();
        this.refundCount = refunds.paymentCount();
        this.refundAmount = refunds.totalAmount();
        this.refundFee = refunds.totalFee();
        this.refundSettlementAmount = refunds.settlementAmount();
        this.carriedInAmount = carriedInAmount;

        long net = Math.subtractExact(Math.subtractExact(salesSettlementAmount, refundSettlementAmount), carriedInAmount);
        this.settlementAmount = Math.max(net, 0);
        this.carriedOutAmount = net < 0 ? Math.negateExact(net) : 0;
        this.status = SettlementStatus.PENDING;
    }

    public static Settlement aggregate(Store store, LocalDate settlementDate, SettlementTotals sales,
                                       LocalDateTime aggregatedAt) {
        return aggregate(store, settlementDate, sales, SettlementTotals.EMPTY, 0, aggregatedAt);
    }

    // 다음 날 01:00 전에는 그날의 배달완료가 더 들어올 수 있어 만들지 않는다
    public static Settlement aggregate(Store store, LocalDate settlementDate, SettlementTotals sales,
                                       SettlementTotals refunds, long carriedInAmount, LocalDateTime aggregatedAt) {
        if (store == null || settlementDate == null || sales == null || refunds == null || aggregatedAt == null) {
            throw new IllegalArgumentException("정산 집계에 필요한 값이 없습니다.");
        }
        if (carriedInAmount < 0) {
            throw new IllegalArgumentException("이월받은 금액은 0 이상이어야 합니다: " + carriedInAmount);
        }
        LocalDate lastClosed = SettlementPeriod.lastConfirmedDate(aggregatedAt);
        if (settlementDate.isAfter(lastClosed)) {
            throw new IllegalArgumentException(
                    "아직 집계할 수 없는 날짜입니다: " + settlementDate + " (" + lastClosed + "까지 집계 가능)");
        }
        return new Settlement(store, settlementDate, sales, refunds, carriedInAmount);
    }

    // 이 시각 전에 환불된 것까지 이 정산에서 차감한다 (이 시각은 포함하지 않음)
    public LocalDateTime periodEnd() {
        return settlementDate.plusDays(1).atStartOfDay();
    }

    // PENDING에서만 확정할 수 있다
    public void confirm(LocalDateTime confirmedAt) {
        if (confirmedAt == null) {
            throw new IllegalArgumentException("확정 시각이 필요합니다.");
        }
        if (status != SettlementStatus.PENDING) {
            throw new InvalidSettlementStatusException(
                    "확정 대기(PENDING) 상태의 정산만 확정할 수 있습니다. 현재 상태: " + status);
        }
        this.status = SettlementStatus.CONFIRMED;
        this.confirmedAt = confirmedAt;
    }

    // 이미 지급한 정산은 다시 지급하지 않는다
    public void markPaid(LocalDateTime paidAt) {
        if (paidAt == null) {
            throw new IllegalArgumentException("지급 시각이 필요합니다.");
        }
        if (status != SettlementStatus.CONFIRMED) {
            throw new InvalidSettlementStatusException(
                    "확정(CONFIRMED) 상태의 정산만 지급할 수 있습니다. 현재 상태: " + status);
        }
        if (paidAt.isBefore(confirmedAt)) {
            throw new IllegalArgumentException("지급 시각은 확정 시각보다 앞설 수 없습니다.");
        }
        this.status = SettlementStatus.PAID;
        this.paidAt = paidAt;
    }
}
