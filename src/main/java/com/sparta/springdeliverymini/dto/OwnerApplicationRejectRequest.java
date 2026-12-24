package com.sparta.springdeliverymini.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

// 사유는 신청자에게 그대로 보인다
public record OwnerApplicationRejectRequest(
        @NotBlank(message = "거절 사유를 입력해야 합니다.")
        @Size(max = 255, message = "거절 사유는 255자 이하여야 합니다.")
        String reason
) {
}
