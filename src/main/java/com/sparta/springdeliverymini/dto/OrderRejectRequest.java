package com.sparta.springdeliverymini.dto;

import jakarta.validation.constraints.NotBlank;

// 주문 거절 요청 — 사유 코드가 지금 고를 수 있는 값인지, 설명 형식이 맞는지는 Service·엔티티가 확인
public record OrderRejectRequest(
        @NotBlank(message = "거절 사유를 골라야 합니다.")
        String reasonCode,
        String detail
) {
}
