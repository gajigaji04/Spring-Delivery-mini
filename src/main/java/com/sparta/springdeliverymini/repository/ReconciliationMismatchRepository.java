package com.sparta.springdeliverymini.repository;

import com.sparta.springdeliverymini.entity.ReconciliationMismatch;
import com.sparta.springdeliverymini.entity.ReconciliationMismatchStatus;
import com.sparta.springdeliverymini.entity.ReconciliationMismatchType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ReconciliationMismatchRepository extends JpaRepository<ReconciliationMismatch, Long> {

    @EntityGraph(attributePaths = {"firstRun", "lastRun"})
    Slice<ReconciliationMismatch> findAllByStatus(ReconciliationMismatchStatus status, Pageable pageable);

    List<ReconciliationMismatch> findAllByStatusOrderByIdAsc(ReconciliationMismatchStatus status);

    long countByStatusAndType(ReconciliationMismatchStatus status, ReconciliationMismatchType type);
}
