package com.sparta.springdeliverymini.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

// 점주는 토큰의 회원으로 정한다
public record StoreCreateRequest(
        @NotBlank(message = "매장 이름을 입력해야 합니다.")
        @Size(max = 50, message = "매장 이름은 50자 이하여야 합니다.")
        String name
) {
}
