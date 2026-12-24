package com.sparta.springdeliverymini.social;

import com.sparta.springdeliverymini.config.SocialLoginProperties;
import com.sparta.springdeliverymini.exception.ErrorCode;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;

// 콜백이 끝난 뒤 돌아갈 프론트 주소를 만든다. 결과는 result나 error 쿼리로 알리고 토큰은 URL에 넣지 않는다
@Component
@RequiredArgsConstructor
public class SocialLoginRedirects {

    private final SocialLoginProperties properties;

    public void loggedIn(HttpServletResponse response) throws IOException {
        response.sendRedirect(builder().queryParam("result", "login").toUriString());
    }

    public void linked(HttpServletResponse response, String provider) throws IOException {
        response.sendRedirect(builder().queryParam("result", "linked").queryParam("provider", provider).toUriString());
    }

    public void error(HttpServletResponse response, ErrorCode code) throws IOException {
        response.sendRedirect(builder().queryParam("error", code.name()).toUriString());
    }

    private UriComponentsBuilder builder() {
        return UriComponentsBuilder.fromUriString(properties.frontendCallbackUrl());
    }
}
