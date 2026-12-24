package com.sparta.springdeliverymini.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

// amount는 화면이 보낸 값이라 믿지 않고 주문 총액과 비교한다. 다르면 승인을 요청하지 않는다.
// 토스 주문번호는 우리 주문 id와 헷갈리지 않도록 tossOrderId로 받는다
public record TossConfirmRequest(
        @NotNull(message = "주문 ID를 입력해야 합니다.")
        Long orderId,

        @NotBlank(message = "paymentKey를 입력해야 합니다.")
        @Size(max = 200, message = "paymentKey는 200자 이하여야 합니다.")
        String paymentKey,

        @NotBlank(message = "토스 주문번호를 입력해야 합니다.")
        @Size(min = 6, max = 64, message = "토스 주문번호는 6~64자여야 합니다.")
        String tossOrderId,

        @NotNull(message = "결제 금액을 입력해야 합니다.")
        Long amount
) {
}
