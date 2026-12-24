package com.sparta.springdeliverymini.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;

import java.net.URI;
import java.time.Duration;

// email-verification.*
//
// url: 메일에 넣을 프론트 주소. 토큰은 서버 로그에 남지 않도록 # 뒤에 붙인다.
// resend-cooldown: 로그인한 회원이 아무 주소로나 메일을 반복해서 보내지 못하게 한다.
@ConfigurationProperties(prefix = "email-verification")
public record EmailVerificationProperties(String url, Duration ttl, Duration resendCooldown) {

    public EmailVerificationProperties {
        if (!StringUtils.hasText(url)) {
            throw new IllegalArgumentException("email-verification.url(EMAIL_VERIFICATION_URL)이 필요합니다.");
        }
        url = url.trim();
        URI uri = URI.create(url);
        if (!"https".equals(uri.getScheme()) && !"http".equals(uri.getScheme())) {
            throw new IllegalArgumentException("email-verification.url은 http(s) 주소여야 합니다.");
        }
        if (uri.getRawFragment() != null || url.endsWith("#")) {
            throw new IllegalArgumentException("email-verification.url에는 #을 넣지 않습니다 (토큰을 #token=으로 붙임).");
        }
        if (ttl == null || ttl.isNegative() || ttl.isZero()) {
            throw new IllegalArgumentException("email-verification.ttl은 0보다 커야 합니다.");
        }
        if (resendCooldown == null || resendCooldown.isNegative()) {
            throw new IllegalArgumentException("email-verification.resend-cooldown은 0 이상이어야 합니다.");
        }
    }

    public String linkFor(String rawToken) {
        return url + "#token=" + rawToken;
    }
}
