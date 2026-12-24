package com.sparta.springdeliverymini.service;

import com.sparta.springdeliverymini.dto.LoginResponse;

// Refresh Token 원문은 쿠키로만 내려보내고 DB와 로그에는 남기지 않는다
public record IssuedTokens(LoginResponse body, String refreshToken) {

    // 원문이 로그에 찍히지 않게 한다
    @Override
    public String toString() {
        return "IssuedTokens[body=" + body + ", refreshToken=***]";
    }
}
