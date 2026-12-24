package com.sparta.springdeliverymini.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

// 금액은 받지 않고 주문 총액을 쓴다.
// paymentMethod가 enum이면 "CASH"가 JSON 변환에서 실패해 "카드만 가능"이라고 알려 줄 수 없다. 그래서 String으로 받는다
public record PaymentRequest(
        @NotNull(message = "주문 ID를 입력해야 합니다.")
        Long orderId,

        @NotBlank(message = "결제 수단을 입력해야 합니다.")
        String paymentMethod
) {
}
