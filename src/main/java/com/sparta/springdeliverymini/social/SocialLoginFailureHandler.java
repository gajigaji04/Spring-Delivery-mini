package com.sparta.springdeliverymini.social;

import com.sparta.springdeliverymini.exception.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;

// 콜백 실패를 프론트에 ?error=code로 알린다. 자세한 원인은 로그에만 남긴다.
// 시작 기록 쿠키가 없으면 10분이 지났거나 다른 탭이 덮어쓴 것이다
@Slf4j
@Component
@RequiredArgsConstructor
public class SocialLoginFailureHandler implements AuthenticationFailureHandler {

    private final SocialLoginRedirects redirects;

    @Override
    public void onAuthenticationFailure(HttpServletRequest request, HttpServletResponse response,
                                        AuthenticationException exception) throws IOException {
        String oauthError = exception instanceof OAuth2AuthenticationException e ? e.getError().getErrorCode() : null;
        ErrorCode code = switch (oauthError == null ? "" : oauthError) {
            case "access_denied" -> ErrorCode.OAUTH2_CANCELLED;
            case "authorization_request_not_found" -> ErrorCode.OAUTH2_REQUEST_EXPIRED;
            default -> ErrorCode.OAUTH2_FAILED;
        };
        if (code == ErrorCode.OAUTH2_CANCELLED) {
            log.info("소셜 로그인 취소 uri={}", request.getRequestURI());
        } else {
            // error_description에는 사용자 입력이 섞일 수 있어 응답에 넣지 않는다
            log.warn("소셜 로그인 실패 uri={}, oauthError={}, message={}",
                    request.getRequestURI(), oauthError, exception.getMessage());
        }
        redirects.error(response, code);
    }
}
