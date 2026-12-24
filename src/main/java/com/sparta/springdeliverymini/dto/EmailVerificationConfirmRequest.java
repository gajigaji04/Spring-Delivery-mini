package com.sparta.springdeliverymini.dto;

import jakarta.validation.constraints.NotBlank;

// token은 메일 링크의 # 뒤에 있는 값
public record EmailVerificationConfirmRequest(
        @NotBlank(message = "인증 토큰이 필요합니다.")
        String token
) {
}
