package com.sparta.springdeliverymini.repository;

import com.sparta.springdeliverymini.entity.ReconciliationRun;
import com.sparta.springdeliverymini.entity.ReconciliationRunStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;

public interface ReconciliationRunRepository extends JpaRepository<ReconciliationRun, Long> {

    Slice<ReconciliationRun> findAllBy(Pageable pageable);

    boolean existsByTargetDateAndStatus(LocalDate targetDate, ReconciliationRunStatus status);

    // 판정을 미룬 결제 없이 끝난 대사가 있는지 — 없으면 그 날짜를 다시 대사
    boolean existsByTargetDateAndStatusAndInProgressCount(LocalDate targetDate, ReconciliationRunStatus status,
                                                          int inProgressCount);
}
