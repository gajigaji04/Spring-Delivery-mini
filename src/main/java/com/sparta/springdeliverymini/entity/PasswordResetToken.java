package com.sparta.springdeliverymini.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Duration;
import java.time.LocalDateTime;

// 비밀번호 재설정 링크 1개. 원문은 저장하지 않고 해시만 저장한다.
// 사용하거나, 새 링크를 발급하거나, 비밀번호를 바꾸면 usedAt을 채워 무효로 만든다
@Entity
@Table(name = "password_reset_tokens")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PasswordResetToken {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, updatable = false)
    private Long userId;

    @Column(nullable = false, updatable = false, unique = true, length = 64)
    private String tokenHash;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(nullable = false, updatable = false)
    private LocalDateTime expiresAt;

    private LocalDateTime usedAt;

    private PasswordResetToken(Long userId, String tokenHash, LocalDateTime createdAt, LocalDateTime expiresAt) {
        this.userId = userId;
        this.tokenHash = tokenHash;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
    }

    public static PasswordResetToken issue(Long userId, String tokenHash, LocalDateTime now, Duration ttl) {
        if (userId == null || tokenHash == null || tokenHash.isBlank() || now == null
                || ttl == null || ttl.isNegative() || ttl.isZero()) {
            throw new IllegalArgumentException("비밀번호 재설정 토큰 생성에 필요한 값이 올바르지 않습니다.");
        }
        return new PasswordResetToken(userId, tokenHash, now, now.plus(ttl));
    }

    // 만료 시각과 같으면 쓸 수 없다
    public boolean isUsable(LocalDateTime now) {
        return usedAt == null && now.isBefore(expiresAt);
    }

    // 부르는 쪽에서 isUsable을 먼저 확인한다
    public void use(LocalDateTime now) {
        if (!isUsable(now)) {
            throw new IllegalStateException("이미 사용했거나 만료된 비밀번호 재설정 토큰입니다.");
        }
        this.usedAt = now;
    }
}
