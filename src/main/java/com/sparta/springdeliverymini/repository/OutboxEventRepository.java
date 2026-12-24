package com.sparta.springdeliverymini.repository;

import com.sparta.springdeliverymini.entity.OutboxEvent;
import com.sparta.springdeliverymini.entity.OutboxEventStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface OutboxEventRepository extends JpaRepository<OutboxEvent, Long> {

    // 다른 서버가 잡은 이벤트는 건너뛴다.
    // 같은 주문의 앞 이벤트가 PENDING이면 뒤 이벤트를 가져오지 않아 순서가 바뀌지 않는다.
    // FAILED는 막지 않는다. 한 건이 실패했다고 그 주문의 이후 알림까지 막지 않기 위해서다.
    @Query(value = """
            SELECT e.* FROM outbox_events e
            WHERE e.status = 'PENDING' AND e.next_attempt_at <= :now
              AND NOT EXISTS (
                  SELECT 1 FROM outbox_events earlier
                  WHERE earlier.aggregate_type = e.aggregate_type
                    AND earlier.aggregate_id = e.aggregate_id
                    AND earlier.status = 'PENDING'
                    AND earlier.id < e.id)
            ORDER BY e.id
            LIMIT :limit
            FOR UPDATE OF e SKIP LOCKED
            """, nativeQuery = true)
    List<OutboxEvent> findPublishableForUpdate(@Param("now") LocalDateTime now, @Param("limit") int limit);

    Slice<OutboxEvent> findAllByStatus(OutboxEventStatus status, Pageable pageable);

    // 동시에 재발행해도 한 번만 바뀌도록 행을 잠근다
    @Query(value = "SELECT * FROM outbox_events WHERE id = :id FOR UPDATE", nativeQuery = true)
    Optional<OutboxEvent> findByIdForUpdate(@Param("id") Long id);

    // 오래된 순으로 limit건을 잠근다
    @Query(value = """
            SELECT * FROM outbox_events
            WHERE status = 'FAILED'
            ORDER BY id
            LIMIT :limit
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<OutboxEvent> findFailedForUpdate(@Param("limit") int limit);

    long countByStatus(OutboxEventStatus status);

    // 기다리는 이벤트가 없으면 null
    @Query("SELECT MIN(e.createdAt) FROM OutboxEvent e WHERE e.status = :status")
    LocalDateTime findOldestCreatedAt(@Param("status") OutboxEventStatus status);

    // 한 번에 모두 지우면 트랜잭션이 길어지므로 limit건씩 지운다
    @Transactional
    @Modifying
    @Query(value = """
            DELETE FROM outbox_events
            WHERE id IN (
                SELECT id FROM outbox_events
                WHERE status = 'PUBLISHED' AND published_at < :before
                ORDER BY published_at
                LIMIT :limit
                FOR UPDATE SKIP LOCKED)
            """, nativeQuery = true)
    int deletePublishedBefore(@Param("before") LocalDateTime before, @Param("limit") int limit);
}
