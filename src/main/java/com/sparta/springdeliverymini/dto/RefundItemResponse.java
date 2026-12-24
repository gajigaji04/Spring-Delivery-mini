package com.sparta.springdeliverymini.dto;

import com.sparta.springdeliverymini.entity.PaymentRefund;

import java.time.LocalDateTime;

public record RefundItemResponse(
        Long paymentId,
        Long orderId,
        long amount, // 이번 환불 금액
        long feeAmount, // 취소된 수수료
        long settlementAmount, // 차감되는 매장 정산액
        LocalDateTime deliveredAt, // 판매로 정산된 날짜의 기준
        LocalDateTime refundedAt,
        Long refundId) {

    public static RefundItemResponse from(PaymentRefund refund) {
        return new RefundItemResponse(
                refund.getPayment().getId(),
                refund.getPayment().getOrder().getId(),
                refund.getAmount(),
                refund.getFeeAmount(),
                refund.getSettlementAmount(),
                refund.getPayment().getOrder().getDeliveredAt(),
                refund.getRefundedAt(),
                refund.getId()
        );
    }
}
