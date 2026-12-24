package com.sparta.springdeliverymini.dto;

import com.sparta.springdeliverymini.entity.OrderRejection;

import java.time.LocalDateTime;

// 고객과 사장님 모두에게 보인다
public record OrderRejectionResponse(
        String code,
        String reason,
        String detail, // 없으면 null
        LocalDateTime rejectedAt) {

    // 고객이 취소한 주문이면 null
    static OrderRejectionResponse from(OrderRejection rejection) {
        return rejection == null ? null : new OrderRejectionResponse(
                rejection.getCode(), rejection.getReason(), rejection.getDetail(), rejection.getRejectedAt());
    }
}
