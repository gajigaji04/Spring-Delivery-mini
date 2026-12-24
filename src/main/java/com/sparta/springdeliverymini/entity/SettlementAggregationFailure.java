package com.sparta.springdeliverymini.entity;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import jakarta.persistence.*;

import java.time.LocalDate;
import java.time.LocalDateTime;

// 정산 집계 실패 기록. 실패하면 트랜잭션이 롤백돼 아무것도 남지 않으므로, 관리자가 찾아 재집계할 수 있게 따로 남긴다.
// 매장과 날짜마다 한 건이고 다시 실패하면 횟수만 늘린다. 매장 행을 잠근 상태에서만 바꾼다.
@Entity
@Table(name = "settlement_aggregation_failures",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_settlement_aggregation_failures_store_date", columnNames = {"store_id", "settlement_date"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SettlementAggregationFailure {

    static final int MAX_ERROR_LENGTH = 500;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "store_id", nullable = false, updatable = false)
    private Store store;

    @Column(nullable = false, updatable = false)
    private LocalDate settlementDate;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private SettlementAggregationFailureStatus status;

    @Column(nullable = false)
    private int failureCount;

    // 입력값이 섞일 수 있는 DB 오류 상세는 담지 않는다
    @Column(nullable = false, length = MAX_ERROR_LENGTH)
    private String lastError;

    @Column(nullable = false, updatable = false)
    private LocalDateTime firstFailedAt;

    @Column(nullable = false)
    private LocalDateTime lastFailedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "last_failed_by_user_id")
    private User lastFailedBy;

    // RESOLVED일 때만 있다
    private LocalDateTime resolvedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "resolved_by_user_id")
    private User resolvedBy;

    // 집계할 대상이 없어 해결됐으면 null
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "settlement_id")
    private Settlement settlement;

    public SettlementAggregationFailure(Store store, LocalDate settlementDate, String error, User actor,
                                        LocalDateTime failedAt) {
        if (store == null || settlementDate == null || failedAt == null) {
            throw new IllegalArgumentException("집계 실패 기록에 필요한 값이 없습니다.");
        }
        this.store = store;
        this.settlementDate = settlementDate;
        this.status = SettlementAggregationFailureStatus.FAILED;
        this.failureCount = 1;
        this.lastError = truncate(error);
        this.firstFailedAt = failedAt;
        this.lastFailedAt = failedAt;
        this.lastFailedBy = actor;
    }

    public boolean isFailed() {
        return status == SettlementAggregationFailureStatus.FAILED;
    }

    // 해결됐던 기록도 다시 실패하면 FAILED로 되돌린다
    public void recordFailure(String error, User actor, LocalDateTime failedAt) {
        if (failedAt == null) {
            throw new IllegalArgumentException("실패 시각이 필요합니다.");
        }
        this.status = SettlementAggregationFailureStatus.FAILED;
        this.failureCount = Math.addExact(failureCount, 1);
        this.lastError = truncate(error);
        this.lastFailedAt = failedAt;
        this.lastFailedBy = actor;
        this.resolvedAt = null;
        this.resolvedBy = null;
        this.settlement = null;
    }

    // 집계할 대상이 없었으면 settlement는 null
    public void resolve(Settlement settlement, User actor, LocalDateTime resolvedAt) {
        if (resolvedAt == null) {
            throw new IllegalArgumentException("해결 시각이 필요합니다.");
        }
        if (!isFailed()) {
            throw new IllegalStateException("실패(FAILED) 상태의 기록만 해결할 수 있습니다. 현재 상태: " + status);
        }
        this.status = SettlementAggregationFailureStatus.RESOLVED;
        this.resolvedAt = resolvedAt;
        this.resolvedBy = actor;
        this.settlement = settlement;
    }

    private static String truncate(String error) {
        if (error == null || error.isBlank()) {
            return "unknown";
        }
        return error.length() <= MAX_ERROR_LENGTH ? error : error.substring(0, MAX_ERROR_LENGTH);
    }
}
