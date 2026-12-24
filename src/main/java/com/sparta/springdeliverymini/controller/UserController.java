package com.sparta.springdeliverymini.controller;

import lombok.RequiredArgsConstructor;
import com.sparta.springdeliverymini.dto.EmailChangeRequest;
import com.sparta.springdeliverymini.dto.EmailVerificationConfirmRequest;
import com.sparta.springdeliverymini.dto.LoginRequest;
import com.sparta.springdeliverymini.dto.LoginResponse;
import com.sparta.springdeliverymini.dto.MyInfoResponse;
import com.sparta.springdeliverymini.dto.PasswordChangeRequest;
import com.sparta.springdeliverymini.dto.PasswordResetConfirmRequest;
import com.sparta.springdeliverymini.dto.PasswordResetRequest;
import com.sparta.springdeliverymini.dto.SignupRequest;
import com.sparta.springdeliverymini.dto.UserResponse;
import com.sparta.springdeliverymini.exception.ApiException;
import com.sparta.springdeliverymini.service.AuthTokenService;
import com.sparta.springdeliverymini.service.EmailVerificationService;
import com.sparta.springdeliverymini.service.IssuedTokens;
import com.sparta.springdeliverymini.service.PasswordResetService;
import com.sparta.springdeliverymini.service.UserService;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;
    private final AuthTokenService authTokenService;
    private final RefreshTokenCookies refreshTokenCookies;
    private final PasswordResetService passwordResetService;
    private final EmailVerificationService emailVerificationService;

    @PostMapping("/signup")
    public ResponseEntity<UserResponse> signup(@Valid @RequestBody SignupRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(userService.signup(request));
    }

    @PostMapping("/login")
    public ResponseEntity<LoginResponse> login(@Valid @RequestBody LoginRequest request) {
        return withRefreshCookie(userService.login(request));
    }

    // Refresh Token 쿠키로 인증한다. 실패하면 더 쓸 수 없는 쿠키이므로 지운다
    @PostMapping("/refresh")
    public ResponseEntity<LoginResponse> refresh(
            @CookieValue(name = RefreshTokenCookies.NAME, required = false) String refreshToken,
            HttpServletResponse response) {
        IssuedTokens tokens;
        try {
            tokens = authTokenService.refresh(refreshToken);
        } catch (ApiException e) {
            // 본문은 GlobalExceptionHandler가 쓰고, 여기서 넣은 쿠키 헤더는 그대로 나간다
            response.addHeader(HttpHeaders.SET_COOKIE, refreshTokenCookies.expire().toString());
            throw e;
        }
        return withRefreshCookie(tokens);
    }

    // Access Token이 만료돼도 로그아웃할 수 있어야 하므로 토큰 없이 호출하고 항상 204
    @PostMapping("/logout")
    public ResponseEntity<Void> logout(
            @CookieValue(name = RefreshTokenCookies.NAME, required = false) String refreshToken) {
        authTokenService.logout(refreshToken);
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, refreshTokenCookies.expire().toString())
                .build();
    }

    private ResponseEntity<LoginResponse> withRefreshCookie(IssuedTokens tokens) {
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, refreshTokenCookies.create(tokens.refreshToken()).toString())
                .body(tokens.body());
    }

    @GetMapping("/me")
    public MyInfoResponse me(Authentication authentication) {
        return userService.getMyInfo(authentication.getName());
    }

    // 쿠키로 지금 기기를 찾아 그 로그인만 남긴다
    @PatchMapping("/me/password")
    public ResponseEntity<Void> changePassword(
            Authentication authentication,
            @Valid @RequestBody PasswordChangeRequest request,
            @CookieValue(name = RefreshTokenCookies.NAME, required = false) String refreshToken) {
        userService.changePassword(authentication.getName(), request, refreshToken);
        return ResponseEntity.noContent().build();
    }

    @PatchMapping("/me/email")
    public MyInfoResponse changeEmail(Authentication authentication, @Valid @RequestBody EmailChangeRequest request) {
        return userService.changeEmail(authentication.getName(), request);
    }

    @PostMapping("/email-verification/confirm")
    public ResponseEntity<Void> confirmEmailVerification(@Valid @RequestBody EmailVerificationConfirmRequest request) {
        emailVerificationService.confirm(request.token());
        return ResponseEntity.noContent().build();
    }

    // 가입 여부와 관계없이 202
    @PostMapping("/password-reset")
    public ResponseEntity<Void> requestPasswordReset(@Valid @RequestBody PasswordResetRequest request) {
        passwordResetService.requestReset(request.email());
        return ResponseEntity.accepted().build();
    }

    @PostMapping("/password-reset/confirm")
    public ResponseEntity<Void> confirmPasswordReset(@Valid @RequestBody PasswordResetConfirmRequest request) {
        passwordResetService.resetPassword(request.token(), request.newPassword());
        return ResponseEntity.noContent().build();
    }
}
