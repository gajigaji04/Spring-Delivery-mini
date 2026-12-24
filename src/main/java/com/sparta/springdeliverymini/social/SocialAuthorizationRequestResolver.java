package com.sparta.springdeliverymini.social;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;

// 기본 구현은 없는 공급자에서 500이 나므로 null을 돌려줘 404가 되게 한다.
// 연결 요청(mode=link)이면 회원 id를 시작 기록에 넣는다. 쿠키가 무효여도 일반 로그인으로 넘기지 않는다.
// 넘기면 연결하려던 사용자가 새 계정으로 로그인된다
public class SocialAuthorizationRequestResolver implements OAuth2AuthorizationRequestResolver {

    public static final String BASE_URI = DefaultOAuth2AuthorizationRequestResolver.DEFAULT_AUTHORIZATION_REQUEST_BASE_URI;
    public static final String LINK_ATTRIBUTE = "social_link";
    public static final String LINK_INVALID = "invalid";

    private final SocialClientRegistrations registrations;
    private final SocialLinkCookies linkCookies;
    private final DefaultOAuth2AuthorizationRequestResolver delegate;

    public SocialAuthorizationRequestResolver(SocialClientRegistrations registrations, SocialLinkCookies linkCookies) {
        this.registrations = registrations;
        this.linkCookies = linkCookies;
        this.delegate = new DefaultOAuth2AuthorizationRequestResolver(registrations, BASE_URI);
    }

    @Override
    public OAuth2AuthorizationRequest resolve(HttpServletRequest request) {
        String registrationId = registrationIdOf(request);
        if (registrationId == null || registrations.findByRegistrationId(registrationId) == null) {
            return null;
        }
        return withLinkIntent(request, registrationId, delegate.resolve(request));
    }

    @Override
    public OAuth2AuthorizationRequest resolve(HttpServletRequest request, String clientRegistrationId) {
        if (registrations.findByRegistrationId(clientRegistrationId) == null) {
            return null;
        }
        return withLinkIntent(request, clientRegistrationId, delegate.resolve(request, clientRegistrationId));
    }

    private OAuth2AuthorizationRequest withLinkIntent(HttpServletRequest request, String registrationId,
                                                      OAuth2AuthorizationRequest base) {
        if (base == null || !"link".equals(request.getParameter("mode"))) {
            return base;
        }
        String intent = linkCookies.read(request, registrationId).map(String::valueOf).orElse(LINK_INVALID);
        return OAuth2AuthorizationRequest.from(base)
                .attributes(attributes -> attributes.put(LINK_ATTRIBUTE, intent))
                .build();
    }

    // 다른 경로면 null
    private static String registrationIdOf(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        String prefix = BASE_URI + "/";
        if (!path.startsWith(prefix)) {
            return null;
        }
        String id = path.substring(prefix.length());
        return id.isEmpty() || id.contains("/") ? null : id;
    }
}
