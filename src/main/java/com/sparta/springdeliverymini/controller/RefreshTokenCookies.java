package com.sparta.springdeliverymini.controller;

import com.sparta.springdeliverymini.config.RefreshTokenProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import java.time.Duration;

// Refresh Token은 JS가 읽을 수 없도록 응답 본문이 아니라 HttpOnly 쿠키로만 준다.
// 다른 API 요청마다 실리지 않도록 Path를 /api/users로 좁힌다
@Component
@RequiredArgsConstructor
public class RefreshTokenCookies {

    public static final String NAME = "refresh_token";
    static final String PATH = "/api/users";

    private final RefreshTokenProperties properties;

    public ResponseCookie create(String refreshToken) {
        return base(refreshToken).maxAge(properties.ttl()).build();
    }

    // 같은 이름과 Path로 Max-Age=0을 보내야 지워진다
    public ResponseCookie expire() {
        return base("").maxAge(Duration.ZERO).build();
    }

    private ResponseCookie.ResponseCookieBuilder base(String value) {
        return ResponseCookie.from(NAME, value)
                .httpOnly(true)
                .secure(properties.cookieSecure())
                .sameSite(properties.cookieSameSite())
                .path(PATH);
    }
}
