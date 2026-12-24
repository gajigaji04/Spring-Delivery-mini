package com.sparta.deliverybackoffice.auth;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;

// 기존 앱이 발급한 Access Token을 검증한다. 역할은 토큰이 아니라 DB에서 확인한다
@Component
public class AccessTokenVerifier {

    private final SecretKey key;

    // 기존 앱과 같은 JWT_SECRET(Base64). 256비트보다 짧으면 기동 실패
    public AccessTokenVerifier(@Value("${jwt.secret}") String secret) {
        this.key = Keys.hmacShaKeyFor(Decoders.BASE64.decode(secret));
    }

    // 위조, 만료, 형식 오류면 JwtException
    public String verifyAndGetUsername(String token) {
        return Jwts.parser()
                .verifyWith(key)
                .build()
                .parseSignedClaims(token)
                .getPayload()
                .getSubject();
    }
}
