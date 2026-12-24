package com.sparta.springdeliverymini.repository;

import com.sparta.springdeliverymini.entity.ReconciliationMismatch;
import com.sparta.springdeliverymini.entity.ReconciliationMismatchStatus;
import com.sparta.springdeliverymini.entity.ReconciliationMismatchType;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ReconciliationMismatchRepository extends JpaRepository<ReconciliationMismatch, Long> {

    @EntityGraph(attributePaths = {"firstRun", "lastRun", "handledBy"})
    Slice<ReconciliationMismatch> findAllByStatus(ReconciliationMismatchStatus status, Pageable pageable);

    List<ReconciliationMismatch> findAllByStatusAndTypeIn(ReconciliationMismatchStatus status,
                                                          Collection<ReconciliationMismatchType> types);

    // 대사 결과 저장용 — 행 잠금 (관리자의 닫기와 한 번에 하나씩)
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT m FROM ReconciliationMismatch m WHERE m.status = :status AND m.type IN :types ORDER BY m.id")
    List<ReconciliationMismatch> findAllForUpdate(@Param("status") ReconciliationMismatchStatus status,
                                                  @Param("types") Collection<ReconciliationMismatchType> types);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT m FROM ReconciliationMismatch m WHERE m.id = :id")
    Optional<ReconciliationMismatch> findByIdForUpdate(@Param("id") Long id);

    // 관리자가 마지막으로 닫은 같은 불일치
    Optional<ReconciliationMismatch> findFirstByReferenceKeyAndTypeAndStatusOrderByIdDesc(
            String referenceKey, ReconciliationMismatchType type, ReconciliationMismatchStatus status);

    long countByStatusAndType(ReconciliationMismatchStatus status, ReconciliationMismatchType type);
}
