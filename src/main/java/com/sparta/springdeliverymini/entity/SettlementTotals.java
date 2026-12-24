package com.sparta.springdeliverymini.entity;

import java.util.List;

// 정산 금액의 합계. 조회와 집계가 같은 계산을 쓰도록 한곳에 뒀다.
// 결제마다 저장된 금액을 더하기만 하고 다시 반올림하지 않는다. long 범위를 넘으면 ArithmeticException
public record SettlementTotals(int paymentCount, long totalAmount, long totalFee, long settlementAmount) {

    public static final SettlementTotals EMPTY = new SettlementTotals(0, 0, 0, 0);

    public static SettlementTotals of(List<Payment> payments) {
        long totalAmount = 0;
        long totalFee = 0;
        long settlementAmount = 0;
        for (Payment payment : payments) {
            totalAmount = Math.addExact(totalAmount, payment.getAmount());
            totalFee = Math.addExact(totalFee, payment.getFeeAmount());
            settlementAmount = Math.addExact(settlementAmount, payment.getSettlementAmount());
        }
        return new SettlementTotals(payments.size(), totalAmount, totalFee, settlementAmount);
    }

    // 건수는 환불 횟수다. 한 결제를 두 번 부분 환불하면 2건
    public static SettlementTotals ofRefunds(List<PaymentRefund> refunds) {
        long totalAmount = 0;
        long totalFee = 0;
        long settlementAmount = 0;
        for (PaymentRefund refund : refunds) {
            totalAmount = Math.addExact(totalAmount, refund.getAmount());
            totalFee = Math.addExact(totalFee, refund.getFeeAmount());
            settlementAmount = Math.addExact(settlementAmount, refund.getSettlementAmount());
        }
        return new SettlementTotals(refunds.size(), totalAmount, totalFee, settlementAmount);
    }
}
