package com.sparta.springdeliverymini.dto;

import com.sparta.springdeliverymini.entity.Payment;

import java.math.BigDecimal;
import java.time.LocalDateTime;

// 수수료와 정산액은 고객에게 보이면 안 되므로 PaymentResponse와 나눴다
public record SettlementItemResponse(
        Long paymentId,
        Long orderId,
        long amount,
        BigDecimal feeRate, // 결제할 때의 수수료율
        long feeAmount,
        long settlementAmount, // amount - feeAmount
        LocalDateTime paidAt,
        LocalDateTime deliveredAt) { // 정산 날짜의 기준

    public static SettlementItemResponse from(Payment payment) {
        return new SettlementItemResponse(
                payment.getId(),
                payment.getOrder().getId(),
                payment.getAmount(),
                payment.getFeeRate(),
                payment.getFeeAmount(),
                payment.getSettlementAmount(),
                payment.getPaidAt(),
                payment.getOrder().getDeliveredAt()
        );
    }
}
