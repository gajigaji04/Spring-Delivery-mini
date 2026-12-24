package com.sparta.springdeliverymini.dto;

import com.sparta.springdeliverymini.entity.Role;

// password는 공개 데모 비밀번호. 관리자는 null이고 체험 로그인 API를 쓴다
public record DemoAccountResponse(Role role, String username, String password) {
}
