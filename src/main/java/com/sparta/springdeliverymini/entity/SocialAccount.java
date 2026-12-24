package com.sparta.springdeliverymini.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

// 회원에 연결된 소셜 계정. 연결을 해제하면 행을 지운다.
// 같은 소셜 계정의 중복 가입과 한 회원의 공급자별 중복 연결은 UNIQUE가 막는다
@Entity
@Table(name = "social_accounts")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SocialAccount extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false, updatable = false)
    private Long userId;

    // 공급자를 추가할 때 마이그레이션이 필요 없도록 문자열로 둔다
    @Column(nullable = false, length = 20, updatable = false)
    private String provider;

    @Column(nullable = false, length = 255, updatable = false)
    private String providerUserId;

    public SocialAccount(Long userId, String provider, String providerUserId) {
        if (userId == null || provider == null || provider.isBlank()
                || providerUserId == null || providerUserId.isBlank()) {
            throw new IllegalArgumentException("소셜 계정 연결에 필요한 값이 없습니다.");
        }
        if (providerUserId.length() > 255) {
            throw new IllegalArgumentException("소셜 회원 식별자가 너무 깁니다.");
        }
        this.userId = userId;
        this.provider = provider;
        this.providerUserId = providerUserId;
    }
}
