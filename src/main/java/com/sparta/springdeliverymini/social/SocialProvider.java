package com.sparta.springdeliverymini.social;

import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.user.OAuth2User;

// 소셜 로그인 공급자마다 다른 부분. 공급자를 추가하려면 이 인터페이스를 구현하고 설정에 키를 넣는다
public interface SocialProvider {

    // URL과 DB에 쓰는 id. 소문자 20자 이하
    String registrationId();

    ClientRegistration clientRegistration(String clientId, String clientSecret, String redirectUri);

    // 이메일과 닉네임은 바뀔 수 있어 쓰지 않는다
    String providerUserId(OAuth2User user);

    // 공급자의 응답 형식이 바뀐 경우 로그인 실패로 처리한다
    static String requiredAttribute(OAuth2User user, String name) {
        Object value = user.getAttributes().get(name);
        if (value == null || value.toString().isBlank()) {
            throw new OAuth2AuthenticationException(new OAuth2Error("invalid_user_info"),
                    "공급자 응답에 회원 식별자(" + name + ")가 없습니다.");
        }
        return value.toString();
    }
}
