package com.sparta.springdeliverymini.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;

// 대사 실행 1회 (V33 토스, V34 정산) — 끝난 결과만 저장하고 이후 바꾸지 않음
@Entity
@Table(name = "reconciliation_runs")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ReconciliationRun extends BaseEntity {

    private static final int MAX_ERROR_LENGTH = 500;

    // 하루 거래 합계 (내부 원장 · 비교 대상 — 토스 대사는 토스 거래, 정산 대사는 정산 기록의 판매·환불)
    // 화면에서 규모를 보는 참고 값. 일치 판정은 합계가 아니라 결제 1건씩 함
    // (합계는 서로 다른 오류가 상쇄돼 맞아 보일 수 있음)
    public record Totals(long internalApproved, long internalCanceled, long comparedApproved, long comparedCanceled) {
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20, updatable = false)
    private ReconciliationKind kind;

    @Column(nullable = false, updatable = false)
    private LocalDate targetDate;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20, updatable = false)
    private ReconciliationRunStatus status;

    @Column(nullable = false, updatable = false)
    private int checkedCount;

    // 복구·취소가 아직 진행 중이라 판정을 미룬 결제 수 — 0보다 크면 다음 주기에 같은 날짜를 다시 대사
    @Column(nullable = false, updatable = false)
    private int inProgressCount;

    @Column(nullable = false, updatable = false)
    private int mismatchCount;

    // 이 서비스의 주문번호 형식이 아닌 거래 수 (같은 토스 상점을 쓰는 다른 곳의 거래)
    @Column(nullable = false, updatable = false)
    private int ignoredCount;

    @Column(nullable = false, updatable = false)
    private long internalApprovedAmount;

    @Column(nullable = false, updatable = false)
    private long internalCanceledAmount;

    @Column(nullable = false, updatable = false)
    private long comparedApprovedAmount;

    @Column(nullable = false, updatable = false)
    private long comparedCanceledAmount;

    @Column(length = 500, updatable = false)
    private String error;

    @Column(nullable = false, updatable = false)
    private LocalDateTime startedAt;

    @Column(nullable = false, updatable = false)
    private LocalDateTime finishedAt;

    private ReconciliationRun(ReconciliationKind kind, LocalDate targetDate, ReconciliationRunStatus status, LocalDateTime startedAt,
                              LocalDateTime finishedAt) {
        this.kind = kind;
        this.targetDate = targetDate;
        this.status = status;
        this.startedAt = startedAt;
        this.finishedAt = finishedAt;
    }

    public static ReconciliationRun completed(ReconciliationKind kind, LocalDate targetDate, int checked, int inProgress, int mismatched,
                                              int ignored, Totals totals, LocalDateTime startedAt,
                                              LocalDateTime finishedAt) {
        ReconciliationRun run = new ReconciliationRun(kind, targetDate, ReconciliationRunStatus.COMPLETED,
                startedAt, finishedAt);
        run.checkedCount = checked;
        run.inProgressCount = inProgress;
        run.mismatchCount = mismatched;
        run.ignoredCount = ignored;
        run.internalApprovedAmount = totals.internalApproved();
        run.internalCanceledAmount = totals.internalCanceled();
        run.comparedApprovedAmount = totals.comparedApproved();
        run.comparedCanceledAmount = totals.comparedCanceled();
        return run;
    }

    public static ReconciliationRun failed(ReconciliationKind kind, LocalDate targetDate, String error, LocalDateTime startedAt,
                                           LocalDateTime finishedAt) {
        ReconciliationRun run = new ReconciliationRun(kind, targetDate, ReconciliationRunStatus.FAILED,
                startedAt, finishedAt);
        String text = error == null ? "알 수 없는 오류" : error;
        run.error = text.length() <= MAX_ERROR_LENGTH ? text : text.substring(0, MAX_ERROR_LENGTH);
        return run;
    }
}
