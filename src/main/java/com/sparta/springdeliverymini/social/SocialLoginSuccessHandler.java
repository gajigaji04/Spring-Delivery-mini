package com.sparta.springdeliverymini.social;

import com.sparta.springdeliverymini.controller.RefreshTokenCookies;
import com.sparta.springdeliverymini.exception.ApiException;
import com.sparta.springdeliverymini.exception.ErrorCode;
import com.sparta.springdeliverymini.service.IssuedTokens;
import com.sparta.springdeliverymini.service.SocialAccountService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;

// 공급자 인증이 끝나면 우리 회원으로 로그인시키거나 기존 회원에 연결한다.
// Access Token은 URL에 남지 않도록 주지 않고, 프론트가 쿠키로 재발급받는다.
// 이미 연결된 계정 같은 오류는 ?error=code로 프론트에 알린다
@Slf4j
@Component
@RequiredArgsConstructor
public class SocialLoginSuccessHandler implements AuthenticationSuccessHandler {

    private final SocialClientRegistrations registrations;
    private final SocialAccountService socialAccountService;
    private final RefreshTokenCookies refreshTokenCookies;
    private final SocialLoginRedirects redirects;

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
                                        Authentication authentication) throws IOException {
        OAuth2AuthenticationToken token = (OAuth2AuthenticationToken) authentication;
        String providerId = token.getAuthorizedClientRegistrationId();
        String linkIntent = linkIntentOf(request);
        try {
            SocialProvider provider = registrations.provider(providerId).orElseThrow(() ->
                    new ApiException(HttpStatus.NOT_FOUND,
                            ErrorCode.SOCIAL_PROVIDER_NOT_SUPPORTED, "지원하지 않는 소셜 로그인입니다."));
            String providerUserId = provider.providerUserId(token.getPrincipal());

            if (linkIntent == null) {
                IssuedTokens tokens = socialAccountService.login(providerId, providerUserId);
                response.addHeader(HttpHeaders.SET_COOKIE, refreshTokenCookies.create(tokens.refreshToken()).toString());
                redirects.loggedIn(response);
                return;
            }
            if (SocialAuthorizationRequestResolver.LINK_INVALID.equals(linkIntent)) {
                redirects.error(response, ErrorCode.SOCIAL_LINK_EXPIRED);
                return;
            }
            socialAccountService.link(Long.valueOf(linkIntent), providerId, providerUserId);
            redirects.linked(response, providerId);
        } catch (ApiException e) {
            log.warn("소셜 로그인 처리 실패 provider={}, link={}, status={}, code={}",
                    providerId, linkIntent != null, e.getStatus().value(), e.getCode());
            redirects.error(response, e.getCode() != null ? e.getCode() : ErrorCode.OAUTH2_FAILED);
        }
    }

    // 일반 로그인이면 null
    private static String linkIntentOf(HttpServletRequest request) {
        Object removed = request.getAttribute(CookieAuthorizationRequestRepository.REMOVED_REQUEST_ATTRIBUTE);
        if (removed instanceof OAuth2AuthorizationRequest authorizationRequest) {
            return authorizationRequest.getAttribute(SocialAuthorizationRequestResolver.LINK_ATTRIBUTE);
        }
        return null;
    }
}
