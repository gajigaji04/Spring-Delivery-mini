package com.sparta.springdeliverymini.social;

import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.AuthenticationMethod;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.stereotype.Component;

// 회원번호(id)로 구분한다. 동의 없이 오는 값이라 닉네임과 이메일은 요청하지 않는다.
// 카카오 콘솔에서 Client Secret을 "사용함"으로 둬야 한다
@Component
public class KakaoSocialProvider implements SocialProvider {

    @Override
    public String registrationId() {
        return "kakao";
    }

    @Override
    public ClientRegistration clientRegistration(String clientId, String clientSecret, String redirectUri) {
        return ClientRegistration.withRegistrationId(registrationId())
                .clientName("Kakao")
                .clientId(clientId)
                .clientSecret(clientSecret)
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_POST)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri(redirectUri)
                .authorizationUri("https://kauth.kakao.com/oauth/authorize")
                .tokenUri("https://kauth.kakao.com/oauth/token")
                .userInfoUri("https://kapi.kakao.com/v2/user/me")
                .userInfoAuthenticationMethod(AuthenticationMethod.HEADER)
                .userNameAttributeName("id")
                .build();
    }

    @Override
    public String providerUserId(OAuth2User user) {
        // 숫자로 오지만 공급자마다 형식이 달라 문자열로 저장한다
        return SocialProvider.requiredAttribute(user, "id");
    }
}
