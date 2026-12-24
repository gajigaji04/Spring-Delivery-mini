package com.sparta.springdeliverymini.repository;

import com.sparta.springdeliverymini.entity.Notification;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface NotificationRepository extends JpaRepository<Notification, Long> {

    Slice<Notification> findAllByRecipientUserId(Long recipientUserId, Pageable pageable);

    long countByRecipientUserIdAndReadAtIsNull(Long recipientUserId);

    // 처음 읽은 시각을 유지하고, 발송기가 바꾸는 발송 상태를 덮어쓰지 않도록 read_at만 바꾼다
    @Modifying
    @Query(value = "UPDATE notifications SET read_at = :now WHERE id = :id AND read_at IS NULL", nativeQuery = true)
    int markReadIfUnread(@Param("id") Long id, @Param("now") LocalDateTime now);

    // 다른 서버가 잡은 알림은 건너뛴다
    @Query(value = """
            SELECT * FROM notifications
            WHERE send_status = 'PENDING' AND next_send_at <= :now
            ORDER BY id
            LIMIT :limit
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<Notification> findSendableForUpdate(@Param("now") LocalDateTime now, @Param("limit") int limit);
}
