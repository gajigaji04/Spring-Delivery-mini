package com.sparta.springdeliverymini.dto;

import com.sparta.springdeliverymini.entity.OrderStatus;
import com.sparta.springdeliverymini.entity.Payment;
import com.sparta.springdeliverymini.entity.PaymentMethod;
import com.sparta.springdeliverymini.entity.PaymentStatus;

import java.time.LocalDateTime;

public record PaymentResponse(
        Long id,
        Long orderId,
        long amount,
        PaymentMethod paymentMethod,
        OrderStatus orderStatus,
        LocalDateTime paidAt,
        PaymentStatus status,
        LocalDateTime cancelledAt, // 취소되지 않았으면 null
        LocalDateTime refundedAt, // 전액 환불이 끝나지 않았으면 null
        long refundedAmount) { // 누적 환불액

    public static PaymentResponse from(Payment payment) {
        return new PaymentResponse(
                payment.getId(),
                payment.getOrder().getId(),
                payment.getAmount(),
                payment.getPaymentMethod(),
                payment.getOrder().getStatus(),
                payment.getPaidAt(),
                payment.getStatus(),
                payment.getCancelledAt(),
                payment.getRefundedAt(),
                payment.getRefundedAmount()
        );
    }

    // 같은 키로 다시 요청했을 때 돌려줄 처음 응답을 만든다. 이후 환불됐어도 결제 직후의 상태를 준다
    public static PaymentResponse atPayment(Payment payment) {
        return new PaymentResponse(
                payment.getId(),
                payment.getOrder().getId(),
                payment.getAmount(),
                payment.getPaymentMethod(),
                OrderStatus.PAYMENT_COMPLETED,
                payment.getPaidAt(),
                PaymentStatus.COMPLETED,
                null,
                null,
                0
        );
    }
}
