package com.sparta.springdeliverymini.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

// 금액과 매장은 받지 않고 서버가 메뉴로 정한다. 모든 항목이 같은 매장의 메뉴여야 한다
public record OrderCreateRequest(
        @NotEmpty(message = "주문 항목을 1개 이상 담아야 합니다.")
        @Size(max = 50, message = "주문 항목은 50개 이하여야 합니다.")
        List<@NotNull(message = "주문 항목이 비어 있습니다.") @Valid OrderItemRequest> items,

        // 형식은 DeliveryAddress가 확인한다
        String zipCode,
        String roadAddress,
        String detailAddress, // 선택

        // 선택. 형식은 Order가 확인한다
        String deliveryRequest
) {

    // 요청사항 없이 만들 때
    public OrderCreateRequest(List<OrderItemRequest> items, String zipCode, String roadAddress, String detailAddress) {
        this(items, zipCode, roadAddress, detailAddress, null);
    }
}
