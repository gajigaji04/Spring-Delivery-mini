package com.sparta.springdeliverymini.dto;

import com.sparta.springdeliverymini.entity.ReconciliationRun;
import com.sparta.springdeliverymini.entity.ReconciliationRunStatus;

import java.time.LocalDate;
import java.time.LocalDateTime;

// 토스 대사 실행 결과 (V33)
public record ReconciliationRunResponse(Long id, LocalDate targetDate, ReconciliationRunStatus status, int checkedCount,
                                        int inProgressCount, int mismatchCount, int ignoredCount,
                                        long internalApprovedAmount, long internalCanceledAmount,
                                        long pgApprovedAmount, long pgCanceledAmount, String error,
                                        LocalDateTime startedAt, LocalDateTime finishedAt) {

    public static ReconciliationRunResponse from(ReconciliationRun run) {
        return new ReconciliationRunResponse(run.getId(), run.getTargetDate(), run.getStatus(), run.getCheckedCount(),
                run.getInProgressCount(), run.getMismatchCount(), run.getIgnoredCount(),
                run.getInternalApprovedAmount(), run.getInternalCanceledAmount(), run.getPgApprovedAmount(),
                run.getPgCanceledAmount(), run.getError(), run.getStartedAt(), run.getFinishedAt());
    }
}
