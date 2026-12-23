package com.sparta.springdeliverymini.dto;

import com.sparta.springdeliverymini.entity.OrderRejection;

import java.time.LocalDateTime;

// 매장이 거절한 주문의 사유 — 고객·사장님 모두에게 보임
public record OrderRejectionResponse(
        String code,
        String reason,
        String detail,            // 사장님이 덧붙인 설명 (없으면 null)
        LocalDateTime rejectedAt) {

    // 거절이 아닌 주문(고객 취소 포함)은 null
    static OrderRejectionResponse from(OrderRejection rejection) {
        return rejection == null ? null : new OrderRejectionResponse(
                rejection.getCode(), rejection.getReason(), rejection.getDetail(), rejection.getRejectedAt());
    }
}
