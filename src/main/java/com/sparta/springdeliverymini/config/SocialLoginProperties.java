package com.sparta.springdeliverymini.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;

import java.net.URI;
import java.util.Map;

// social.*
//
// frontend-callback-url: 결과를 돌려보낼 프론트 주소. 요청 파라미터로 받으면 임의 사이트로 보낼 수 있어 설정으로만 정한다.
// redirect-base-url: 공급자 콜백 주소의 앞부분. 프록시를 거치면 요청의 Host가 API 도메인이 되므로 배포에서는 프론트 주소로 고정한다.
// providers.{id}: 키가 둘 다 비어 있으면 그 공급자를 끄고, 하나만 있으면 기동하지 않는다.
@ConfigurationProperties(prefix = "social")
public record SocialLoginProperties(String frontendCallbackUrl, Map<String, Client> providers, String redirectBaseUrl) {

    static final String CALLBACK_PATH = "/login/oauth2/code/{registrationId}";

    public SocialLoginProperties {
        providers = providers == null ? Map.of() : Map.copyOf(providers);
        if (!StringUtils.hasText(frontendCallbackUrl)) {
            throw new IllegalArgumentException("social.frontend-callback-url이 비어 있습니다.");
        }
        URI uri;
        try {
            uri = URI.create(frontendCallbackUrl.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("social.frontend-callback-url 형식이 올바르지 않습니다: " + frontendCallbackUrl);
        }
        // 결과를 쿼리로 붙이므로 쿼리가 없는 주소만 받는다
        if (!("http".equals(uri.getScheme()) || "https".equals(uri.getScheme()))
                || uri.getHost() == null || uri.getQuery() != null || uri.getFragment() != null) {
            throw new IllegalArgumentException(
                    "social.frontend-callback-url은 쿼리 없는 http(s) 절대 주소여야 합니다: " + frontendCallbackUrl);
        }
        frontendCallbackUrl = frontendCallbackUrl.trim();
        redirectBaseUrl = normalizeRedirectBaseUrl(redirectBaseUrl);
        providers.forEach((id, client) -> {
            if (client != null && client.partiallyConfigured()) {
                throw new IllegalArgumentException(
                        "social.providers." + id + "는 client-id와 client-secret을 모두 설정하거나 모두 비워야 합니다.");
            }
        });
    }

    // 공급자 콘솔에 등록한 주소와 정확히 같아야 하므로 경로 없는 origin만 받는다
    private static String normalizeRedirectBaseUrl(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        String trimmed = value.trim();
        String withoutSlash = trimmed.endsWith("/") ? trimmed.substring(0, trimmed.length() - 1) : trimmed;
        URI uri;
        try {
            uri = URI.create(withoutSlash);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("social.redirect-base-url 형식이 올바르지 않습니다: " + value);
        }
        if (!("http".equals(uri.getScheme()) || "https".equals(uri.getScheme())) || uri.getHost() == null
                || !uri.getRawPath().isEmpty() || uri.getQuery() != null || uri.getFragment() != null) {
            throw new IllegalArgumentException(
                    "social.redirect-base-url은 경로·쿼리 없는 http(s) 주소여야 합니다 (예: https://app.example.com): " + value);
        }
        return withoutSlash;
    }

    // 고정 주소가 없으면 Spring Security가 요청 기준으로 {baseUrl}을 채운다
    public String redirectUriTemplate() {
        return (redirectBaseUrl == null ? "{baseUrl}" : redirectBaseUrl) + CALLBACK_PATH;
    }

    public record Client(String clientId, String clientSecret) {

        public boolean configured() {
            return StringUtils.hasText(clientId) && StringUtils.hasText(clientSecret);
        }

        boolean partiallyConfigured() {
            return StringUtils.hasText(clientId) != StringUtils.hasText(clientSecret);
        }

        // 시크릿이 로그에 찍히지 않게 한다
        @Override
        public String toString() {
            return "Client[clientId=" + clientId + ", clientSecret=***]";
        }
    }
}
