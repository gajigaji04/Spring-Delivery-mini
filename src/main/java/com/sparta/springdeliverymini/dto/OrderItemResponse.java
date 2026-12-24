package com.sparta.springdeliverymini.dto;

import com.sparta.springdeliverymini.entity.OrderItem;

// 이름과 단가는 주문 당시의 값
public record OrderItemResponse(
        Long menuId,
        String menuName,
        long unitPrice,
        int quantity,
        long linePrice) { // 단가 × 수량

    public static OrderItemResponse from(OrderItem item) {
        return new OrderItemResponse(
                item.getMenu().getId(), // 지연 로딩이어도 id는 메뉴를 조회하지 않고 읽는다
                item.getMenuName(),
                item.getUnitPrice(),
                item.getQuantity(),
                item.getLinePrice()
        );
    }
}
