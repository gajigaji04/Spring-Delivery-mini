package com.sparta.springdeliverymini.dto;

import com.sparta.springdeliverymini.entity.OrderStatus;
import jakarta.validation.constraints.NotNull;

// ORDER_ACCEPTED, COOKING, DELIVERING, DELIVERY_COMPLETED만 받는다
public record OrderStatusUpdateRequest(
        @NotNull(message = "변경할 주문 상태를 입력해야 합니다.")
        OrderStatus status
) {
}
