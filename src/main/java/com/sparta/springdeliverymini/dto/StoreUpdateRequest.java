package com.sparta.springdeliverymini.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

// 가게 정보 수정 요청 (V30) — 보낸 값으로 통째로 바꿈(PUT), 소개를 비우거나 빼면 지워짐
// 점주·수수료율은 받지 않음: 점주는 바꿀 수 없고, 수수료율은 관리자 API로만 변경
public record StoreUpdateRequest(
        @NotBlank(message = "매장 이름을 입력해야 합니다.")
        @Size(max = 50, message = "매장 이름은 50자 이하여야 합니다.")
        String name,

        @Size(max = 255, message = "가게 소개는 255자 이하여야 합니다.")
        String description
) {
}
