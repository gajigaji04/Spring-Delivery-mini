package com.sparta.springdeliverymini.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Duration;
import java.time.LocalDateTime;

// 이메일 인증 링크 1개. 원문은 저장하지 않고 해시만 저장한다.
// 인증할 주소를 함께 저장해, 인증이 끝나야 users.email이 바뀐다
@Entity
@Table(name = "email_verification_tokens")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class EmailVerificationToken {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, updatable = false)
    private Long userId;

    @Column(nullable = false, updatable = false)
    private String email;

    @Column(nullable = false, updatable = false, unique = true, length = 64)
    private String tokenHash;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(nullable = false, updatable = false)
    private LocalDateTime expiresAt;

    private LocalDateTime usedAt;

    private EmailVerificationToken(Long userId, String email, String tokenHash,
                                   LocalDateTime createdAt, LocalDateTime expiresAt) {
        this.userId = userId;
        this.email = email;
        this.tokenHash = tokenHash;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
    }

    // email은 User.normalizeEmail을 거친 값이어야 한다
    public static EmailVerificationToken issue(Long userId, String email, String tokenHash,
                                               LocalDateTime now, Duration ttl) {
        if (userId == null || email == null || email.isBlank() || tokenHash == null || tokenHash.isBlank()
                || now == null || ttl == null || ttl.isNegative() || ttl.isZero()) {
            throw new IllegalArgumentException("이메일 인증 토큰 생성에 필요한 값이 올바르지 않습니다.");
        }
        return new EmailVerificationToken(userId, email, tokenHash, now, now.plus(ttl));
    }

    // 만료 시각과 같으면 쓸 수 없다
    public boolean isUsable(LocalDateTime now) {
        return usedAt == null && now.isBefore(expiresAt);
    }

    // 부르는 쪽에서 isUsable을 먼저 확인한다
    public void use(LocalDateTime now) {
        if (!isUsable(now)) {
            throw new IllegalStateException("이미 사용했거나 만료된 이메일 인증 토큰입니다.");
        }
        this.usedAt = now;
    }
}
