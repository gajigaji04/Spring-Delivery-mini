package com.sparta.springdeliverymini.social;

import io.jsonwebtoken.io.Decoders;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.Optional;

// 콜백까지 기억할 값을 쿠키에 두므로 변조할 수 없게 서명한다.
// 서명이 Access Token으로 쓰일 수 없도록 jwt.secret에서 용도가 다른 키를 만들어 쓴다.
// 회원 id와 state 정도라 암호화는 하지 않는다
@Component
public class SocialCookieSigner {

    private static final String ALGORITHM = "HmacSHA256";
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DECODER = Base64.getUrlDecoder();

    private final SecretKeySpec key;

    public SocialCookieSigner(@Value("${jwt.secret}") String jwtSecret) {
        byte[] master = Decoders.BASE64.decode(jwtSecret);
        this.key = new SecretKeySpec(hmac(new SecretKeySpec(master, ALGORITHM),
                "social-login-cookie".getBytes(StandardCharsets.UTF_8)), ALGORITHM);
    }

    // base64url(payload).base64url(HMAC)
    public String sign(String payload) {
        String body = ENCODER.encodeToString(payload.getBytes(StandardCharsets.UTF_8));
        return body + "." + ENCODER.encodeToString(hmac(key, body.getBytes(StandardCharsets.US_ASCII)));
    }

    // 서명이 다르거나 형식이 틀리면 비어 있다
    public Optional<String> verify(String value) {
        if (value == null) {
            return Optional.empty();
        }
        int dot = value.indexOf('.');
        if (dot <= 0 || dot != value.lastIndexOf('.')) {
            return Optional.empty();
        }
        String body = value.substring(0, dot);
        try {
            byte[] expected = hmac(key, body.getBytes(StandardCharsets.US_ASCII));
            byte[] actual = DECODER.decode(value.substring(dot + 1));
            // 걸린 시간으로 서명을 추측할 수 없도록 고정 시간으로 비교한다
            if (!MessageDigest.isEqual(expected, actual)) {
                return Optional.empty();
            }
            return Optional.of(new String(DECODER.decode(body), StandardCharsets.UTF_8));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    private static byte[] hmac(SecretKeySpec key, byte[] data) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            return mac.doFinal(data);
        } catch (GeneralSecurityException e) {
            // 모든 JVM에 있는 알고리즘이라 나지 않는다
            throw new IllegalStateException(e);
        }
    }
}
