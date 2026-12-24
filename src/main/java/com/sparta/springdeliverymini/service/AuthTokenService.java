package com.sparta.springdeliverymini.service;

import com.sparta.springdeliverymini.config.RefreshTokenProperties;
import com.sparta.springdeliverymini.dto.LoginResponse;
import com.sparta.springdeliverymini.entity.RefreshToken;
import com.sparta.springdeliverymini.entity.RefreshTokenRevokeReason;
import com.sparta.springdeliverymini.entity.User;
import com.sparta.springdeliverymini.exception.ApiException;
import com.sparta.springdeliverymini.exception.ErrorCode;
import com.sparta.springdeliverymini.jwt.JwtProvider;
import com.sparta.springdeliverymini.repository.RefreshTokenRepository;
import com.sparta.springdeliverymini.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.regex.Pattern;

// Access Token과 Refresh Token의 발급, 재발급, 폐기.
//
// - Refresh Token이 유실되면 모두 로그아웃되므로 Redis가 아니라 DB에 둔다.
// - 유효한지는 어차피 DB 행으로 판단하므로 JWT 대신 무작위 값을 쓰고, DB에는 해시만 저장한다.
// - 이미 재발급에 쓴 토큰이 다시 오면 탈취로 보고 같은 로그인에서 나온 토큰을 모두 폐기한다.
// - 동시에 재발급해도 재사용으로 처리되므로 프론트는 재발급 요청을 한 번에 하나만 보내야 한다.
@Slf4j
@Service
@RequiredArgsConstructor
public class AuthTokenService {

    private static final int TOKEN_BYTES = 32;
    private static final Pattern TOKEN_FORMAT = Pattern.compile("^[A-Za-z0-9_-]{43}$");

    private final RefreshTokenRepository refreshTokenRepository;
    private final UserRepository userRepository;
    private final JwtProvider jwtProvider;
    private final RefreshTokenProperties properties;
    private final Clock clock;
    private final SecureRandom secureRandom = new SecureRandom();

    // 로그인 트랜잭션 안에서 부른다
    @Transactional(propagation = Propagation.MANDATORY)
    public IssuedTokens issue(User user) {
        String raw = newRawToken();
        refreshTokenRepository.save(RefreshToken.issue(user.getId(), hash(raw), LocalDateTime.now(clock),
                properties.ttl(), properties.absoluteTtl()));
        return new IssuedTokens(accessTokenOf(user), raw);
    }

    // 재사용을 감지하면 계열 폐기를 커밋한 채로 401을 줘야 한다. 롤백되면 탈취된 토큰이 살아남는다
    @Transactional(noRollbackFor = ApiException.class)
    public IssuedTokens refresh(String rawToken) {
        LocalDateTime now = LocalDateTime.now(clock);

        RefreshToken current = findForUpdate(rawToken);

        if (current.isRevoked()) {
            if (current.isRotated()) {
                // 이미 재발급에 쓴 토큰이 다시 왔다
                int revoked = refreshTokenRepository.revokeFamily(
                        current.getFamilyId(), now, RefreshTokenRevokeReason.REUSE_DETECTED);
                log.warn("Refresh Token 재사용 감지 — 계열 전체 폐기 userId={}, familyId={}, revoked={}",
                        current.getUserId(), current.getFamilyId(), revoked);
                throw new ApiException(HttpStatus.UNAUTHORIZED, ErrorCode.REFRESH_TOKEN_REUSED,
                        "이미 사용된 Refresh Token입니다. 다시 로그인해주세요.");
            }
            throw new ApiException(HttpStatus.UNAUTHORIZED, ErrorCode.REFRESH_TOKEN_REVOKED,
                    "폐기된 Refresh Token입니다. 다시 로그인해주세요.");
        }
        // expiresAt에는 계열의 절대 만료 시각도 반영돼 있다
        if (current.isExpired(now)) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, ErrorCode.REFRESH_TOKEN_EXPIRED,
                    "Refresh Token이 만료되었습니다. 다시 로그인해주세요.");
        }

        // 로그인한 뒤 바뀐 역할을 반영하도록 DB에서 읽는다
        User user = userRepository.findById(current.getUserId()).orElse(null);
        if (user == null) {
            refreshTokenRepository.revokeFamily(current.getFamilyId(), now, RefreshTokenRevokeReason.LOGOUT);
            throw new ApiException(HttpStatus.UNAUTHORIZED, ErrorCode.REFRESH_TOKEN_INVALID, "존재하지 않는 회원입니다.");
        }

        String raw = newRawToken();
        refreshTokenRepository.save(current.rotate(hash(raw), now, properties.ttl()));
        return new IssuedTokens(accessTokenOf(user), raw);
    }

    // 이 로그인만 끊고 다른 기기는 유지한다. 모르는 토큰이나 이미 폐기된 토큰이어도 성공으로 응답한다.
    // 이미 발급한 Access Token은 만료될 때까지 유효하다
    @Transactional
    public void logout(String rawToken) {
        if (rawToken == null || !TOKEN_FORMAT.matcher(rawToken).matches()) {
            return;
        }
        refreshTokenRepository.findByTokenHashForUpdate(hash(rawToken)).ifPresent(token ->
                refreshTokenRepository.revokeFamily(token.getFamilyId(), LocalDateTime.now(clock),
                        RefreshTokenRevokeReason.LOGOUT));
    }

    // 비밀번호를 바꾸면 지금 기기를 뺀 로그인을 모두 끊는다. 지금 기기를 확인할 수 없으면 전부 끊는다
    @Transactional(propagation = Propagation.MANDATORY)
    public int revokeOtherSessions(Long userId, String currentRawToken) {
        LocalDateTime now = LocalDateTime.now(clock);
        RefreshToken current = currentRawToken == null || !TOKEN_FORMAT.matcher(currentRawToken).matches()
                ? null
                : refreshTokenRepository.findByTokenHashForUpdate(hash(currentRawToken))
                        .filter(t -> t.getUserId().equals(userId) && !t.isRevoked() && !t.isExpired(now))
                        .orElse(null);
        if (current == null) {
            return refreshTokenRepository.revokeAllOfUser(userId, now, RefreshTokenRevokeReason.PASSWORD_CHANGED);
        }
        return refreshTokenRepository.revokeAllOfUserExceptFamily(userId, current.getFamilyId(), now,
                RefreshTokenRevokeReason.PASSWORD_CHANGED);
    }

    private RefreshToken findForUpdate(String rawToken) {
        // 형식이 다르면 DB를 조회하지 않는다. 모르는 토큰과 같은 응답을 준다
        if (rawToken == null || !TOKEN_FORMAT.matcher(rawToken).matches()) {
            throw invalidToken();
        }
        return refreshTokenRepository.findByTokenHashForUpdate(hash(rawToken)).orElseThrow(this::invalidToken);
    }

    private ApiException invalidToken() {
        return new ApiException(HttpStatus.UNAUTHORIZED, ErrorCode.REFRESH_TOKEN_INVALID,
                "유효하지 않은 Refresh Token입니다. 다시 로그인해주세요.");
    }

    private LoginResponse accessTokenOf(User user) {
        return LoginResponse.bearer(jwtProvider.createToken(user.getUsername(), user.getRole()),
                jwtProvider.getExpirationSeconds());
    }

    private String newRawToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String hash(String rawToken) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
