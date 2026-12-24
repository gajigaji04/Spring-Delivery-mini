package com.sparta.springdeliverymini.social;

import org.springframework.security.config.oauth2.client.CommonOAuth2Provider;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.stereotype.Component;

// ID 토큰의 sub로 회원을 구분한다. 저장하지 않는 이메일과 프로필은 받지 않도록 scope는 openid만 요청한다
@Component
public class GoogleSocialProvider implements SocialProvider {

    @Override
    public String registrationId() {
        return "google";
    }

    @Override
    public ClientRegistration clientRegistration(String clientId, String clientSecret, String redirectUri) {
        // scope와 콜백 주소만 바꾸고 나머지는 Spring Security 기본값을 쓴다
        return CommonOAuth2Provider.GOOGLE.getBuilder(registrationId())
                .clientId(clientId)
                .clientSecret(clientSecret)
                .redirectUri(redirectUri)
                .scope("openid")
                .build();
    }

    @Override
    public String providerUserId(OAuth2User user) {
        return SocialProvider.requiredAttribute(user, "sub");
    }
}
