package com.sparta.springdeliverymini.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

// 비밀번호가 없는 소셜 회원이 처음 설정할 때는 currentPassword를 생략한다
public record PasswordChangeRequest(
        String currentPassword,

        // BCrypt는 72바이트까지만 처리한다
        @NotBlank(message = "새 비밀번호를 입력해야 합니다.")
        @Size(min = 8, max = 72, message = "비밀번호는 8~72자여야 합니다.")
        String newPassword
) {
}
