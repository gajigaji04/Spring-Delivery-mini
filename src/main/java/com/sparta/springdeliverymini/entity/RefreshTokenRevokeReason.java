package com.sparta.springdeliverymini.entity;

public enum RefreshTokenRevokeReason {
    // 재발급에 썼다. 이 토큰이 다시 오면 탈취로 본다
    ROTATED,
    LOGOUT,
    // 같은 계열에서 재사용이 감지됐다
    REUSE_DETECTED,
    // 비밀번호를 바꿔 다른 로그인을 끊었다
    PASSWORD_CHANGED
}
