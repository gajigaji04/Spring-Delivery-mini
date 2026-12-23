package com.sparta.springdeliverymini.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

// 매장 수수료율 변경 이력 (감사 기록, V29) — 누가 언제 얼마에서 얼마로 바꿨는지 (docs/money-policy.md)
// - 수수료율 변경과 같은 트랜잭션에서 INSERT → 값만 바뀌고 이력이 빠지는 일 없음
// - 한 번 저장하면 바꾸지 않음. 값이 그대로인 요청은 이력을 남기지 않음 (AdminStoreService, DB CHECK)
// - 수수료율 null = 매장 수수료율 없음(공통 수수료율 사용) — 0%와 다른 값
@Entity
@Table(name = "store_fee_rate_histories")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class StoreFeeRateHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "store_id", nullable = false, updatable = false)
    private Store store;

    @Column(precision = 5, scale = 4, updatable = false)
    private BigDecimal previousRate;

    @Column(precision = 5, scale = 4, updatable = false)
    private BigDecimal newRate;

    // 요청 값이 아니라 인증된 관리자(DB에서 조회한 User)
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "changed_by", nullable = false, updatable = false)
    private User changedBy;

    @Column(nullable = false, updatable = false)
    private LocalDateTime changedAt;

    // 수수료율을 바꾼 직후에 만듦 → 새 값은 매장의 현재 값
    public StoreFeeRateHistory(Store store, BigDecimal previousRate, User changedBy, LocalDateTime changedAt) {
        if (store == null || changedBy == null || changedAt == null) {
            throw new IllegalArgumentException("수수료율 변경 이력에 필요한 값이 없습니다.");
        }
        this.store = store;
        this.previousRate = previousRate;
        this.newRate = store.getFeeRate();
        this.changedBy = changedBy;
        this.changedAt = changedAt;
    }
}
