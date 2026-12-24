package com.sparta.springdeliverymini.dto;

import com.sparta.springdeliverymini.entity.Payment;
import com.sparta.springdeliverymini.entity.PaymentRefund;
import com.sparta.springdeliverymini.entity.SettlementPeriod;
import com.sparta.springdeliverymini.entity.SettlementTotals;
import com.sparta.springdeliverymini.entity.Store;

import java.time.LocalDate;
import java.util.List;

// 기간 정산. 판매는 배달완료 시각, 환불은 환불 시각 기준이라 나중에 환불돼도 판매 내역은 바뀌지 않는다.
// 이월과 실제 지급액은 일 정산 기록에서 본다
public record StoreSettlementResponse(
        Long storeId,
        String storeName,
        LocalDate from, // 포함
        LocalDate to, // 포함
        int paymentCount,
        long totalAmount,
        long totalFee,
        long settlementAmount, // totalAmount - totalFee
        List<SettlementItemResponse> items, // 배달완료 시각 순
        int refundCount,
        long refundAmount,
        long refundFee, // 취소된 수수료
        long refundSettlementAmount, // 차감되는 매장 정산액
        long netSettlementAmount, // 판매 정산액 - 환불 정산액. 음수일 수 있다
        List<RefundItemResponse> refunds) { // 환불 시각 순

    public static StoreSettlementResponse of(Store store, SettlementPeriod period,
                                             List<Payment> sales, List<PaymentRefund> refunds) {
        SettlementTotals salesTotals = SettlementTotals.of(sales);
        SettlementTotals refundTotals = SettlementTotals.ofRefunds(refunds);

        return new StoreSettlementResponse(
                store.getId(),
                store.getName(),
                period.from(),
                period.to(),
                salesTotals.paymentCount(),
                salesTotals.totalAmount(),
                salesTotals.totalFee(),
                salesTotals.settlementAmount(),
                sales.stream().map(SettlementItemResponse::from).toList(),
                refundTotals.paymentCount(),
                refundTotals.totalAmount(),
                refundTotals.totalFee(),
                refundTotals.settlementAmount(),
                Math.subtractExact(salesTotals.settlementAmount(), refundTotals.settlementAmount()),
                refunds.stream().map(RefundItemResponse::from).toList()
        );
    }
}
