package com.sparta.deliverybackoffice.auth;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;

// 기존 앱(JwtProvider)이 발급한 Access Token 검증 — 이 모듈은 토큰을 발급하지 않음
// 토큰의 role은 읽지 않음: 역할은 DB의 현재 값으로 판단 (JwtAuthenticationFilter)
@Component
public class AccessTokenVerifier {

    private final SecretKey key;

    // 기존 앱과 같은 JWT_SECRET(Base64). 256비트보다 짧으면 기동 실패
    public AccessTokenVerifier(@Value("${jwt.secret}") String secret) {
        this.key = Keys.hmacShaKeyFor(Decoders.BASE64.decode(secret));
    }

    // 서명 위조·만료·형식 오류 → JwtException
    public String verifyAndGetUsername(String token) {
        return Jwts.parser()
                .verifyWith(key)
                .build()
                .parseSignedClaims(token)
                .getPayload()
                .getSubject();
    }
}
