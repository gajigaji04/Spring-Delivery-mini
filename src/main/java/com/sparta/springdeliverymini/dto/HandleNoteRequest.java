package com.sparta.springdeliverymini.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

// 운영자 처리 메모 (V34) — 자동으로 해결되지 않은 돈 문제를 닫는 근거라 필수
public record HandleNoteRequest(
        @NotBlank(message = "처리 내용을 입력해야 합니다.")
        @Size(max = 500, message = "처리 내용은 500자 이하여야 합니다.")
        String note
) {
}
