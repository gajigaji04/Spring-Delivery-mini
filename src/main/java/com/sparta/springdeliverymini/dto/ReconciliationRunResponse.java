package com.sparta.springdeliverymini.dto;

import com.sparta.springdeliverymini.entity.ReconciliationKind;
import com.sparta.springdeliverymini.entity.ReconciliationRun;
import com.sparta.springdeliverymini.entity.ReconciliationRunStatus;

import java.time.LocalDate;
import java.time.LocalDateTime;

// 대사 실행 결과 (V33, V34) — compared*: 토스 금액 또는 정산에 적힌 금액
public record ReconciliationRunResponse(Long id, ReconciliationKind kind, LocalDate targetDate, ReconciliationRunStatus status, int checkedCount,
                                        int inProgressCount, int mismatchCount, int ignoredCount,
                                        long internalApprovedAmount, long internalCanceledAmount,
                                        long comparedApprovedAmount, long comparedCanceledAmount, String error,
                                        LocalDateTime startedAt, LocalDateTime finishedAt) {

    public static ReconciliationRunResponse from(ReconciliationRun run) {
        return new ReconciliationRunResponse(run.getId(), run.getKind(), run.getTargetDate(), run.getStatus(), run.getCheckedCount(),
                run.getInProgressCount(), run.getMismatchCount(), run.getIgnoredCount(),
                run.getInternalApprovedAmount(), run.getInternalCanceledAmount(), run.getComparedApprovedAmount(),
                run.getComparedCanceledAmount(), run.getError(), run.getStartedAt(), run.getFinishedAt());
    }
}
