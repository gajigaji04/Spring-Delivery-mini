package com.sparta.springdeliverymini.dto;

import com.sparta.springdeliverymini.entity.OrderStatus;
import com.sparta.springdeliverymini.entity.Payment;
import com.sparta.springdeliverymini.entity.PaymentStatus;

import java.time.LocalDateTime;

// 데모 매장에는 다른 방문자의 주문도 있어 고객 정보는 넣지 않는다
public record AdminPaymentResponse(
        Long id,
        Long orderId,
        Long storeId,
        String storeName,
        OrderStatus orderStatus,
        PaymentStatus status,
        long amount,
        long refundedAmount, // 누적 환불액
        long refundableAmount, // 지금 환불할 수 있는 금액. 환불할 수 없는 결제면 0
        boolean gatewayPayment, // 토스를 거친 결제인지
        LocalDateTime paidAt) {

    public static AdminPaymentResponse from(Payment payment) {
        var order = payment.getOrder();
        return new AdminPaymentResponse(
                payment.getId(),
                order.getId(),
                order.getStore().getId(),
                order.getStore().getName(),
                order.getStatus(),
                payment.getStatus(),
                payment.getAmount(),
                payment.getRefundedAmount(),
                payment.isRefundable() ? payment.refundableAmount() : 0,
                payment.isGatewayPayment(),
                payment.getPaidAt());
    }
}
