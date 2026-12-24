package com.sparta.springdeliverymini.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

// 토스와 내부 기록의 불일치 1건 (V33)
// 결제·정산 기록은 자동으로 고치지 않음: 어느 쪽이 맞는지 서버가 단정할 수 없고, 잘못 고치면 근거까지 사라짐
// 원인이 해결돼 다음 대사에서 일치가 확인되면 RESOLVED (열린 불일치는 날짜와 관계없이 대사 때마다 다시 확인)
@Entity
@Table(name = "reconciliation_mismatches")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ReconciliationMismatch extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "first_run_id", nullable = false, updatable = false)
    private ReconciliationRun firstRun;

    // 마지막으로 이 불일치를 다시 확인한(또는 해결을 확인한) 대사
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "last_run_id", nullable = false)
    private ReconciliationRun lastRun;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30, updatable = false)
    private ReconciliationMismatchType type;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ReconciliationMismatchStatus status;

    @Column(nullable = false, length = 200, updatable = false)
    private String paymentKey;

    @Column(updatable = false)
    private Long orderId;

    // 비교한 금액 — AMOUNT_MISMATCH는 승인 금액, BALANCE_MISMATCH는 남은 금액. 그 쪽에 결제가 없으면 null
    private Long internalAmount;
    private Long pgAmount;

    private LocalDateTime resolvedAt;

    public ReconciliationMismatch(ReconciliationRun run, ReconciliationMismatchType type, String paymentKey,
                                  Long orderId, Long internalAmount, Long pgAmount) {
        this.firstRun = run;
        this.lastRun = run;
        this.type = type;
        this.status = ReconciliationMismatchStatus.OPEN;
        this.paymentKey = paymentKey;
        this.orderId = orderId;
        this.internalAmount = internalAmount;
        this.pgAmount = pgAmount;
    }

    public void seenAgain(ReconciliationRun run, Long internalAmount, Long pgAmount) {
        requireOpen();
        this.lastRun = run;
        this.internalAmount = internalAmount;
        this.pgAmount = pgAmount;
    }

    public void resolve(ReconciliationRun run, LocalDateTime now) {
        requireOpen();
        this.lastRun = run;
        this.status = ReconciliationMismatchStatus.RESOLVED;
        this.resolvedAt = now;
    }

    private void requireOpen() {
        if (status != ReconciliationMismatchStatus.OPEN) {
            throw new IllegalStateException("열린 불일치가 아닙니다: id=" + id + ", status=" + status);
        }
    }
}
