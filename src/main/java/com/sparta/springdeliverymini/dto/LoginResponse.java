package com.sparta.springdeliverymini.dto;

// expiresIn은 Access Token의 수명(초). 클라이언트가 만료되기 전에 재발급하는 데 쓴다.
// Refresh Token은 JS가 읽지 못하도록 쿠키로만 준다
public record LoginResponse(String accessToken, String tokenType, long expiresIn) {

    public static LoginResponse bearer(String accessToken, long expiresIn) {
        return new LoginResponse(accessToken, "Bearer", expiresIn);
    }
}
