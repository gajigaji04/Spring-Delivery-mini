package com.sparta.springdeliverymini.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

// Access Token만 훔친 사람이 이메일을 바꿔 계정을 가져가지 못하도록 현재 비밀번호를 받는다.
// 비밀번호가 없는 소셜 회원은 생략한다
public record EmailChangeRequest(
        @NotBlank(message = "이메일을 입력해야 합니다.")
        @Email(message = "이메일 형식이 올바르지 않습니다.")
        @Size(max = 255, message = "이메일은 255자 이하여야 합니다.")
        String email,

        String currentPassword
) {
}
