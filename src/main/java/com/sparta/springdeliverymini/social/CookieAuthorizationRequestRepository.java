package com.sparta.springdeliverymini.social;

import com.sparta.springdeliverymini.config.RefreshTokenProperties;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.security.oauth2.client.web.AuthorizationRequestRepository;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.util.WebUtils;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Set;

// 소셜 로그인 시작 기록(state 등)을 세션 대신 서명한 HttpOnly 쿠키에 둔다. JWT 서버라 세션을 만들지 않기 위해서다.
//
// - 공급자 사이트에서 돌아오는 요청이라 SameSite를 Strict로 하면 쿠키가 오지 않는다. 그래서 Lax로 고정한다.
// - 두 탭에서 동시에 시작하면 나중 것이 덮어써 먼저 시작한 탭은 실패한다.
// - 쿠키는 클라이언트가 보내는 값이라 Java 직렬화 대신 JSON과 HMAC 서명을 쓴다.
@Slf4j
@Component
@RequiredArgsConstructor
public class CookieAuthorizationRequestRepository implements AuthorizationRequestRepository<OAuth2AuthorizationRequest> {

    public static final String NAME = "oauth2_auth_request";
    static final String PATH = "/login/oauth2/code";
    static final Duration TTL = Duration.ofMinutes(10);
    // SocialLoginSuccessHandler가 계정 연결 요청인지 확인할 때 읽는다
    public static final String REMOVED_REQUEST_ATTRIBUTE = CookieAuthorizationRequestRepository.class.getName() + ".REMOVED";

    private final SocialCookieSigner signer;
    private final SocialLinkCookies linkCookies;
    private final RefreshTokenProperties cookieProperties;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    @Override
    public OAuth2AuthorizationRequest loadAuthorizationRequest(HttpServletRequest request) {
        Cookie cookie = WebUtils.getCookie(request, NAME);
        if (cookie == null) {
            return null;
        }
        return signer.verify(cookie.getValue()).map(this::parse).orElse(null);
    }

    @Override
    public void saveAuthorizationRequest(OAuth2AuthorizationRequest authorizationRequest,
                                         HttpServletRequest request, HttpServletResponse response) {
        if (authorizationRequest == null) {
            response.addHeader(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO).toString());
            return;
        }
        String json = objectMapper.writeValueAsString(new Stored(
                authorizationRequest.getAuthorizationUri(),
                authorizationRequest.getClientId(),
                authorizationRequest.getRedirectUri(),
                authorizationRequest.getScopes(),
                authorizationRequest.getState(),
                authorizationRequest.getAdditionalParameters(),
                authorizationRequest.getAttributes(),
                authorizationRequest.getAuthorizationRequestUri(),
                Instant.now(clock).getEpochSecond()));
        response.addHeader(HttpHeaders.SET_COOKIE, cookie(signer.sign(json), TTL).toString());
        // 연결 요청 쿠키는 한 번만 쓴다
        if (WebUtils.getCookie(request, SocialLinkCookies.NAME) != null) {
            response.addHeader(HttpHeaders.SET_COOKIE, linkCookies.expire().toString());
        }
    }

    @Override
    public OAuth2AuthorizationRequest removeAuthorizationRequest(HttpServletRequest request,
                                                                 HttpServletResponse response) {
        OAuth2AuthorizationRequest loaded = loadAuthorizationRequest(request);
        if (WebUtils.getCookie(request, NAME) != null) {
            response.addHeader(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO).toString());
        }
        if (loaded != null) {
            request.setAttribute(REMOVED_REQUEST_ATTRIBUTE, loaded);
        }
        return loaded;
    }

    private OAuth2AuthorizationRequest parse(String json) {
        try {
            Stored stored = objectMapper.readValue(json, Stored.class);
            if (Instant.now(clock).isAfter(Instant.ofEpochSecond(stored.issuedAt()).plus(TTL))) {
                return null;
            }
            return OAuth2AuthorizationRequest.authorizationCode()
                    .authorizationUri(stored.authorizationUri())
                    .clientId(stored.clientId())
                    .redirectUri(stored.redirectUri())
                    .scopes(stored.scopes())
                    .state(stored.state())
                    .additionalParameters(stored.additionalParameters())
                    .attributes(stored.attributes())
                    .authorizationRequestUri(stored.authorizationRequestUri())
                    .build();
        } catch (JacksonException | IllegalArgumentException e) {
            // 배포하면서 형식이 바뀐 경우. 다시 로그인하게 한다
            log.warn("OAuth2 로그인 시작 기록 쿠키를 읽지 못함: {}", e.getClass().getSimpleName());
            return null;
        }
    }

    private ResponseCookie cookie(String value, Duration maxAge) {
        return ResponseCookie.from(NAME, value)
                .httpOnly(true)
                .secure(cookieProperties.cookieSecure())
                .sameSite("Lax")
                .path(PATH)
                .maxAge(maxAge)
                .build();
    }

    record Stored(String authorizationUri, String clientId, String redirectUri, Set<String> scopes, String state,
                  Map<String, Object> additionalParameters, Map<String, Object> attributes,
                  String authorizationRequestUri, long issuedAt) {
    }
}
