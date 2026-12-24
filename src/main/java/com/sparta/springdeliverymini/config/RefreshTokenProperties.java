package com.sparta.springdeliverymini.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.Set;

// auth.refresh-token.*
//
// ttl: 재발급할 때마다 다시 시작하는 수명
// absolute-ttl: 로그인한 시각부터 세는 최대 수명
// cookie-same-site: 프론트와 API가 같은 사이트면 Strict로 충분하다. 다른 사이트면 None과 cookie-secure=true가 필요하다.
@ConfigurationProperties(prefix = "auth.refresh-token")
public record RefreshTokenProperties(Duration ttl, Duration absoluteTtl, boolean cookieSecure, String cookieSameSite) {

    private static final Set<String> SAME_SITE_VALUES = Set.of("Strict", "Lax", "None");

    public RefreshTokenProperties {
        if (ttl == null || ttl.isNegative() || ttl.isZero()) {
            throw new IllegalArgumentException("auth.refresh-token.ttl은 0보다 커야 합니다: " + ttl);
        }
        // ttl보다 짧으면 ttl 설정이 의미가 없다
        if (absoluteTtl == null || absoluteTtl.compareTo(ttl) < 0) {
            throw new IllegalArgumentException(
                    "auth.refresh-token.absolute-ttl은 ttl 이상이어야 합니다: ttl=" + ttl + ", absolute-ttl=" + absoluteTtl);
        }
        if (cookieSameSite == null || !SAME_SITE_VALUES.contains(cookieSameSite)) {
            throw new IllegalArgumentException(
                    "auth.refresh-token.cookie-same-site는 Strict, Lax, None 중 하나여야 합니다: " + cookieSameSite);
        }
        if ("None".equals(cookieSameSite) && !cookieSecure) {
            throw new IllegalArgumentException("auth.refresh-token.cookie-same-site=None이면 cookie-secure=true여야 합니다.");
        }
    }
}
