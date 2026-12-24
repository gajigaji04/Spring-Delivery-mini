package com.sparta.springdeliverymini.repository;

import com.sparta.springdeliverymini.entity.PasswordResetToken;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Optional;

public interface PasswordResetTokenRepository extends JpaRepository<PasswordResetToken, Long> {

    // 같은 링크를 동시에 열어도 한 번만 쓰이도록 행을 잠근다
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM PasswordResetToken t WHERE t.tokenHash = :tokenHash")
    Optional<PasswordResetToken> findByTokenHashForUpdate(@Param("tokenHash") String tokenHash);

    // 재요청 간격 제한
    boolean existsByUserIdAndCreatedAtAfter(Long userId, LocalDateTime since);

    // 가장 최근 링크만 쓸 수 있게 한다
    @Modifying(flushAutomatically = true)
    @Query("""
            UPDATE PasswordResetToken t SET t.usedAt = :now
            WHERE t.userId = :userId AND t.usedAt IS NULL AND t.expiresAt > :now
            """)
    int invalidateActive(@Param("userId") Long userId, @Param("now") LocalDateTime now);
}
