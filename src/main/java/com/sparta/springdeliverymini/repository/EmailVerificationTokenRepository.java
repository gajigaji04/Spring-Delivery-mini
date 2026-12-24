package com.sparta.springdeliverymini.repository;

import com.sparta.springdeliverymini.entity.EmailVerificationToken;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Optional;

public interface EmailVerificationTokenRepository extends JpaRepository<EmailVerificationToken, Long> {

    // 같은 링크를 동시에 열어도 한 번만 쓰이도록 행을 잠근다
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM EmailVerificationToken t WHERE t.tokenHash = :tokenHash")
    Optional<EmailVerificationToken> findByTokenHashForUpdate(@Param("tokenHash") String tokenHash);

    // 재요청 간격 제한
    boolean existsByUserIdAndCreatedAtAfter(Long userId, LocalDateTime since);

    // 새 링크를 발급하면 이전 링크는 무효라 많아야 1건이다
    Optional<EmailVerificationToken> findFirstByUserIdAndUsedAtIsNullAndExpiresAtAfterOrderByCreatedAtDesc(
            Long userId, LocalDateTime now);

    // 가장 최근 링크만 쓸 수 있게 한다
    @Modifying(flushAutomatically = true)
    @Query("""
            UPDATE EmailVerificationToken t SET t.usedAt = :now
            WHERE t.userId = :userId AND t.usedAt IS NULL AND t.expiresAt > :now
            """)
    int invalidateActive(@Param("userId") Long userId, @Param("now") LocalDateTime now);
}
