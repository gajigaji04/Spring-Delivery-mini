package com.sparta.springdeliverymini.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

// 보낸 값으로 모두 바꾸므로 소개를 빼면 지워진다. 수수료율은 관리자만 바꿀 수 있어 받지 않는다
public record StoreUpdateRequest(
        @NotBlank(message = "매장 이름을 입력해야 합니다.")
        @Size(max = 50, message = "매장 이름은 50자 이하여야 합니다.")
        String name,

        @Size(max = 255, message = "가게 소개는 255자 이하여야 합니다.")
        String description
) {
}
