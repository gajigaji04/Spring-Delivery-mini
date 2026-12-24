package com.sparta.springdeliverymini.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.UUID;

// 원문은 저장하지 않고 해시만 저장한다.
// 로그인 한 번이 계열(familyId) 하나이고, 재발급하면 같은 계열에 새 행을 만들고 이전 행은 폐기한다
@Entity
@Table(name = "refresh_tokens")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RefreshToken {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, updatable = false)
    private Long userId;

    @Column(nullable = false, updatable = false, unique = true, length = 64)
    private String tokenHash;

    @Column(nullable = false, updatable = false)
    private UUID familyId;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(nullable = false, updatable = false)
    private LocalDateTime expiresAt;

    // 계열의 절대 만료 시각. 재발급해도 늘어나지 않아 로그인은 이 시각에 끝난다
    @Column(nullable = false, updatable = false)
    private LocalDateTime familyExpiresAt;

    private LocalDateTime revokedAt;

    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private RefreshTokenRevokeReason revokeReason;

    private RefreshToken(Long userId, String tokenHash, UUID familyId, LocalDateTime createdAt, Duration ttl,
                         LocalDateTime familyExpiresAt) {
        if (userId == null || tokenHash == null || tokenHash.isBlank() || familyId == null || createdAt == null
                || ttl == null || ttl.isNegative() || ttl.isZero()
                || familyExpiresAt == null || !familyExpiresAt.isAfter(createdAt)) {
            throw new IllegalArgumentException("Refresh Token 생성에 필요한 값이 올바르지 않습니다.");
        }
        this.userId = userId;
        this.tokenHash = tokenHash;
        this.familyId = familyId;
        this.createdAt = createdAt;
        this.familyExpiresAt = familyExpiresAt;
        // 토큰 수명과 계열 만료 중 이른 쪽
        LocalDateTime byTtl = createdAt.plus(ttl);
        this.expiresAt = byTtl.isBefore(familyExpiresAt) ? byTtl : familyExpiresAt;
    }

    public static RefreshToken issue(Long userId, String tokenHash, LocalDateTime now, Duration ttl,
                                     Duration absoluteTtl) {
        if (now == null || absoluteTtl == null) {
            throw new IllegalArgumentException("Refresh Token 생성에 필요한 값이 올바르지 않습니다.");
        }
        return new RefreshToken(userId, tokenHash, UUID.randomUUID(), now, ttl, now.plus(absoluteTtl));
    }

    // 만료 시각은 새로 잡되 계열의 절대 만료를 넘지 않는다
    public RefreshToken rotate(String nextTokenHash, LocalDateTime now, Duration ttl) {
        revoke(now, RefreshTokenRevokeReason.ROTATED);
        return new RefreshToken(userId, nextTokenHash, familyId, now, ttl, familyExpiresAt);
    }

    public boolean isRevoked() {
        return revokedAt != null;
    }

    public boolean isRotated() {
        return revokeReason == RefreshTokenRevokeReason.ROTATED;
    }

    // 만료 시각과 같으면 만료로 본다
    public boolean isExpired(LocalDateTime now) {
        return !now.isBefore(expiresAt);
    }

    // 다시 폐기하면 사유가 덮어써져 재사용을 판단할 근거가 사라진다
    public void revoke(LocalDateTime now, RefreshTokenRevokeReason reason) {
        if (now == null || reason == null) {
            throw new IllegalArgumentException("폐기 시각과 사유가 필요합니다.");
        }
        if (isRevoked()) {
            throw new IllegalStateException("이미 폐기된 Refresh Token입니다. 사유: " + revokeReason);
        }
        this.revokedAt = now;
        this.revokeReason = reason;
    }
}
