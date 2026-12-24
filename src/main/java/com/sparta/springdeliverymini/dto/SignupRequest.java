package com.sparta.springdeliverymini.dto;

import com.sparta.springdeliverymini.entity.Role;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record SignupRequest(
        @NotBlank(message = "아이디를 입력해야 합니다.")
        @Size(min = 4, max = 20, message = "아이디는 4~20자여야 합니다.")
        String username,

        // BCrypt는 72바이트까지만 처리한다
        @NotBlank(message = "비밀번호를 입력해야 합니다.")
        @Size(min = 8, max = 72, message = "비밀번호는 8~72자여야 합니다.")
        String password,

        // CUSTOMER만 가입할 수 있다. 사장님은 가입한 뒤 전환을 신청한다
        Role role,

        // 선택. 나중에 내 정보에서 등록할 수 있다
        @Email(message = "이메일 형식이 올바르지 않습니다.")
        @Size(max = 255, message = "이메일은 255자 이하여야 합니다.")
        String email
) {

    // 이메일 없이 가입할 때
    public SignupRequest(String username, String password, Role role) {
        this(username, password, role, null);
    }
}
