package com.sparta.springdeliverymini.dto;

import com.sparta.springdeliverymini.entity.PaymentRefund;
import com.sparta.springdeliverymini.entity.PaymentStatus;

import java.time.LocalDateTime;

// 이번 환불과 결제의 누적 환불 상태
public record PaymentRefundResponse(
        Long refundId,
        Long paymentId,
        Long orderId,
        long amount, // 이번 환불 금액
        long feeAmount, // 함께 취소된 수수료
        long settlementAmount, // 다음 정산에서 차감할 금액
        String reason,
        LocalDateTime refundedAt,
        PaymentStatus paymentStatus,
        long refundedAmount, // 누적 환불액
        long refundableAmount) { // 남은 환불 가능 금액

    public static PaymentRefundResponse of(PaymentRefund refund) {
        var payment = refund.getPayment();
        return new PaymentRefundResponse(
                refund.getId(),
                payment.getId(),
                payment.getOrder().getId(),
                refund.getAmount(),
                refund.getFeeAmount(),
                refund.getSettlementAmount(),
                refund.getReason(),
                refund.getRefundedAt(),
                payment.getStatus(),
                payment.getRefundedAmount(),
                payment.refundableAmount());
    }
}
