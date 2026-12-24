package com.sparta.springdeliverymini.dto;

import com.sparta.springdeliverymini.entity.Order;
import com.sparta.springdeliverymini.entity.OrderStatus;

import java.time.LocalDateTime;
import java.util.List;

public record OrderResponse(
        Long id,
        Long storeId,
        String storeName,
        List<OrderItemResponse> items,
        long totalPrice,
        String deliveryAddress, // 도로명과 상세 주소를 합친 한 줄
        String zipCode, // V18 이전 주문은 null
        String roadAddress,
        String detailAddress,
        String deliveryRequest, // 없으면 null
        OrderStatus status,
        LocalDateTime createdAt,
        LocalDateTime updatedAt, // 마지막 상태 변경 시각
        LocalDateTime deliveredAt, // 배달완료 전에는 null
        OrderRejectionResponse rejection) { // 매장이 거절한 주문만 있다

    public static OrderResponse from(Order order) {
        return new OrderResponse(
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
                OrderRejectionResponse.from(order.getRejection())
        );
    }
}
