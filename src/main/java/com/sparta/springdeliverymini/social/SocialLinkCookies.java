package com.sparta.springdeliverymini.social;

import com.sparta.springdeliverymini.config.RefreshTokenProperties;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;
import org.springframework.web.util.WebUtils;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

// 로그인한 회원이 소셜 계정을 연결하려 한다는 것을 담는 쿠키. 5분 뒤 만료되고 서명으로 회원 id 변조를 막는다.
// 공급자로 갈 때는 페이지 전체가 이동해 Authorization 헤더를 실을 수 없다.
// URL에 넣으면 그 값을 얻은 사람이 자기 소셜 계정을 남의 회원에 연결할 수 있어 쿠키를 쓴다.
@Component
@RequiredArgsConstructor
public class SocialLinkCookies {

    public static final String NAME = "social_link";
    static final String PATH = "/oauth2/authorization";
    static final Duration TTL = Duration.ofMinutes(5);

    private final SocialCookieSigner signer;
    private final RefreshTokenProperties cookieProperties;
    private final Clock clock;

    public ResponseCookie create(Long userId, String provider) {
        String payload = userId + ":" + provider + ":" + Instant.now(clock).getEpochSecond();
        return base(signer.sign(payload)).maxAge(TTL).build();
    }

    public ResponseCookie expire() {
        return base("").maxAge(Duration.ZERO).build();
    }

    // 서명이 다르거나 만료됐거나 다른 공급자면 비어 있다
    public Optional<Long> read(HttpServletRequest request, String provider) {
        Cookie cookie = WebUtils.getCookie(request, NAME);
        if (cookie == null) {
            return Optional.empty();
        }
        return signer.verify(cookie.getValue()).flatMap(payload -> parse(payload, provider));
    }

    private Optional<Long> parse(String payload, String provider) {
        String[] parts = payload.split(":");
        if (parts.length != 3 || !parts[1].equals(provider)) {
            return Optional.empty();
        }
        try {
            long userId = Long.parseLong(parts[0]);
            Instant issuedAt = Instant.ofEpochSecond(Long.parseLong(parts[2]));
            if (Instant.now(clock).isAfter(issuedAt.plus(TTL))) {
                return Optional.empty();
            }
            return Optional.of(userId);
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    private ResponseCookie.ResponseCookieBuilder base(String value) {
        return ResponseCookie.from(NAME, value)
                .httpOnly(true)
                .secure(cookieProperties.cookieSecure())
                .sameSite(cookieProperties.cookieSameSite())
                .path(PATH);
    }
}
