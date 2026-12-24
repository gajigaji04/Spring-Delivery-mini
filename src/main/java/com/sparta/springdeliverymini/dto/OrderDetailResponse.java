package com.sparta.springdeliverymini.dto;

import com.sparta.springdeliverymini.entity.Order;
import com.sparta.springdeliverymini.entity.OrderStatus;
import com.sparta.springdeliverymini.entity.Payment;
import com.sparta.springdeliverymini.entity.PaymentMethod;
import com.sparta.springdeliverymini.entity.PaymentStatus;

import java.time.LocalDateTime;
import java.util.List;

// 주문 상세. 결제 전이면 결제 정보는 null
public record OrderDetailResponse(
        Long id,
        Long storeId,
        String storeName,
        List<OrderItemResponse> items,
        long totalPrice,
        String deliveryAddress,
        String zipCode, // V18 이전 주문은 null
        String roadAddress,
        String detailAddress,
        String deliveryRequest, // 없으면 null
        OrderStatus status,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        LocalDateTime deliveredAt,
        OrderRejectionResponse rejection, // 매장이 거절한 주문만 있다
        PaymentSummary payment) {

    public static OrderDetailResponse of(Order order, Payment payment) {
        return new OrderDetailResponse(
                order.getId(),
                order.getStore().getId(),
                order.getStore().getName(),
                order.getOrderItems().stream().map(OrderItemResponse::from).toList(),
                order.getTotalPrice(),
                order.getDeliveryAddress(),
                order.getAddress() == null ? null : order.getAddress().getZipCode(),
                order.getAddress() == null ? null : order.getAddress().getRoadAddress(),
                order.getAddress() == null ? null : order.getAddress().getDetailAddress(),
                order.getDeliveryRequest(),
                order.getStatus(),
                order.getCreatedAt(),
                order.getUpdatedAt(),
                order.getDeliveredAt(),
                OrderRejectionResponse.from(order.getRejection()),
                payment == null ? null : PaymentSummary.from(payment)
        );
    }

    // 수수료와 정산액은 고객에게 보이면 안 되므로 넣지 않는다
    public record PaymentSummary(
            Long id,
            long amount,
            PaymentMethod paymentMethod,
            PaymentStatus status,
            LocalDateTime paidAt,
            LocalDateTime cancelledAt,
            LocalDateTime refundedAt,
            long refundedAmount) { // 누적 환불액

        static PaymentSummary from(Payment payment) {
            return new PaymentSummary(
                    payment.getId(),
                    payment.getAmount(),
                    payment.getPaymentMethod(),
                    payment.getStatus(),
                    payment.getPaidAt(),
                    payment.getCancelledAt(),
                    payment.getRefundedAt(),
                    payment.getRefundedAmount()
            );
        }
    }
}
