package com.sparta.springdeliverymini.entity;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import jakarta.persistence.*;

import java.time.LocalDateTime;

// 결제 멱등성 기록. 결제와 같은 트랜잭션에 저장하므로 Redis 기록이 사라져도 처음 응답을 돌려줄 수 있다.
// 응답 본문은 저장하지 않고 결제 행으로 다시 만든다
@Entity
@Table(name = "payment_idempotency_keys",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_payment_idempotency_keys_user_key", columnNames = {"user_id", "idempotency_key"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PaymentIdempotencyKey {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, updatable = false)
    private User user;

    @Column(nullable = false, updatable = false, length = 64)
    private String idempotencyKey;

    // 요청 본문의 SHA-256. 같은 키에 다른 요청이면 422
    @Column(nullable = false, updatable = false, length = 64)
    private String fingerprint;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "payment_id", nullable = false, updatable = false, unique = true)
    private Payment payment;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    public PaymentIdempotencyKey(User user, String idempotencyKey, String fingerprint, Payment payment,
                                 LocalDateTime createdAt) {
        if (user == null || idempotencyKey == null || idempotencyKey.isBlank() || fingerprint == null
                || payment == null || createdAt == null) {
            throw new IllegalArgumentException("결제 멱등성 기록에 필요한 값이 없습니다.");
        }
        this.user = user;
        this.idempotencyKey = idempotencyKey;
        this.fingerprint = fingerprint;
        this.payment = payment;
        this.createdAt = createdAt;
    }
}
