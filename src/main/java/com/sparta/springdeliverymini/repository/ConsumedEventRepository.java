package com.sparta.springdeliverymini.repository;

import com.sparta.springdeliverymini.entity.ConsumedEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.UUID;

public interface ConsumedEventRepository extends JpaRepository<ConsumedEvent, UUID> {

    // 처음이면 1, 이미 처리한 이벤트면 0.
    // 같은 이벤트가 동시에 들어오면 뒤 요청은 앞 트랜잭션이 끝나기를 기다린다. 앞 요청이 롤백됐으면 1을 받아 처리한다
    @Modifying
    @Query(value = """
            INSERT INTO consumed_events (event_id, event_type, consumed_at)
            VALUES (:eventId, :eventType, :consumedAt)
            ON CONFLICT (event_id) DO NOTHING
            """, nativeQuery = true)
    int insertIfAbsent(@Param("eventId") UUID eventId,
                       @Param("eventType") String eventType,
                       @Param("consumedAt") LocalDateTime consumedAt);

    // 보관 기간은 같은 메시지가 다시 올 수 있는 기간(토픽과 DLT 보관 기간)보다 길어야 한다
    @Transactional
    @Modifying
    @Query(value = """
            DELETE FROM consumed_events
            WHERE event_id IN (
                SELECT event_id FROM consumed_events
                WHERE consumed_at < :before
                ORDER BY consumed_at
                LIMIT :limit
                FOR UPDATE SKIP LOCKED)
            """, nativeQuery = true)
    int deleteConsumedBefore(@Param("before") LocalDateTime before, @Param("limit") int limit);
}
