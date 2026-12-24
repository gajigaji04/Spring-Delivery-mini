package com.sparta.springdeliverymini.config;

import com.sparta.springdeliverymini.social.CookieAuthorizationRequestRepository;
import com.sparta.springdeliverymini.social.NoOpAuthorizedClientRepository;
import com.sparta.springdeliverymini.social.SocialAuthorizationRequestResolver;
import com.sparta.springdeliverymini.social.SocialClientRegistrations;
import com.sparta.springdeliverymini.social.SocialLinkCookies;
import com.sparta.springdeliverymini.social.SocialLoginFailureHandler;
import com.sparta.springdeliverymini.social.SocialLoginSuccessHandler;
import com.sparta.springdeliverymini.social.SocialProvider;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.oauth2.client.registration.ClientRegistration;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

// SecurityConfig는 이 구성이 있을 때만 소셜 로그인을 켠다. SecurityConfig만 가져오는 @WebMvcTest에는 없다
@Slf4j
@Configuration
@EnableConfigurationProperties(SocialLoginProperties.class)
public class SocialLoginConfig {

    @Bean
    public SocialClientRegistrations socialClientRegistrations(SocialLoginProperties properties,
                                                               List<SocialProvider> providers) {
        Set<String> known = new HashSet<>();
        Map<SocialProvider, ClientRegistration> enabled = new LinkedHashMap<>();
        for (SocialProvider provider : providers) {
            known.add(provider.registrationId());
            SocialLoginProperties.Client client = properties.providers().get(provider.registrationId());
            if (client != null && client.configured()) {
                // 공급자 콘솔에도 같은 콜백 주소를 등록해야 한다
                enabled.put(provider, provider.clientRegistration(client.clientId(), client.clientSecret(),
                        properties.redirectUriTemplate()));
            }
        }
        // 오타를 조용히 무시하지 않고 기동을 막는다
        for (String id : properties.providers().keySet()) {
            if (!known.contains(id)) {
                throw new IllegalStateException("social.providers." + id + "에 해당하는 공급자 구현이 없습니다. 지원: " + known);
            }
        }
        SocialClientRegistrations registrations = new SocialClientRegistrations(enabled);
        log.info("소셜 로그인 공급자 enabled={}", registrations.enabledIds());
        return registrations;
    }

    @Bean
    public SocialLoginSecurity socialLoginSecurity(SocialClientRegistrations registrations,
                                                   SocialLinkCookies linkCookies,
                                                   CookieAuthorizationRequestRepository authorizationRequestRepository,
                                                   SocialLoginSuccessHandler successHandler,
                                                   SocialLoginFailureHandler failureHandler) {
        return http -> http.oauth2Login(oauth2 -> oauth2
                .clientRegistrationRepository(registrations)
                .authorizedClientRepository(new NoOpAuthorizedClientRepository())
                // 지정하지 않으면 Spring Security의 기본 로그인 페이지가 생긴다
                .loginPage("/login")
                .authorizationEndpoint(endpoint -> endpoint
                        .baseUri(SocialAuthorizationRequestResolver.BASE_URI)
                        .authorizationRequestRepository(authorizationRequestRepository)
                        .authorizationRequestResolver(new SocialAuthorizationRequestResolver(registrations, linkCookies)))
                .successHandler(successHandler)
                .failureHandler(failureHandler));
    }

    @FunctionalInterface
    public interface SocialLoginSecurity {
        void configure(HttpSecurity http) throws Exception;
    }
}
