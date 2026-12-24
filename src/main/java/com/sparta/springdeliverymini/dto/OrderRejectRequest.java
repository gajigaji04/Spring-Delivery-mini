package com.sparta.springdeliverymini.dto;

import jakarta.validation.constraints.NotBlank;

// 고를 수 있는 사유인지는 Service가, 설명 형식은 OrderRejection이 확인한다
public record OrderRejectRequest(
        @NotBlank(message = "거절 사유를 골라야 합니다.")
        String reasonCode,
        String detail
) {
}
