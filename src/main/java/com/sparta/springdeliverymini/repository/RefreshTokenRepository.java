package com.sparta.springdeliverymini.repository;

import com.sparta.springdeliverymini.entity.RefreshToken;
import com.sparta.springdeliverymini.entity.RefreshTokenRevokeReason;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, Long> {

    // 동시에 재발급하면 뒤 요청은 폐기된 상태를 읽어 재사용으로 처리되도록 행을 잠근다
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM RefreshToken t WHERE t.tokenHash = :tokenHash")
    Optional<RefreshToken> findByTokenHashForUpdate(@Param("tokenHash") String tokenHash);

    // 이미 폐기된 행의 사유는 바꾸지 않는다. 영속성 컨텍스트의 엔티티는 갱신되지 않으므로 호출한 뒤 상태를 다시 판단하지 않는다
    @Modifying(flushAutomatically = true)
    @Query("""
            UPDATE RefreshToken t SET t.revokedAt = :now, t.revokeReason = :reason
            WHERE t.familyId = :familyId AND t.revokedAt IS NULL
            """)
    int revokeFamily(@Param("familyId") UUID familyId, @Param("now") LocalDateTime now,
                     @Param("reason") RefreshTokenRevokeReason reason);

    // 비밀번호를 재설정하면 모든 로그인을 끊는다
    @Modifying(flushAutomatically = true)
    @Query("""
            UPDATE RefreshToken t SET t.revokedAt = :now, t.revokeReason = :reason
            WHERE t.userId = :userId AND t.revokedAt IS NULL
            """)
    int revokeAllOfUser(@Param("userId") Long userId, @Param("now") LocalDateTime now,
                        @Param("reason") RefreshTokenRevokeReason reason);

    // 지금 기기만 남긴다. UUID 파라미터가 null이면 PostgreSQL이 타입을 추론하지 못해 위 메서드와 나눴다
    @Modifying(flushAutomatically = true)
    @Query("""
            UPDATE RefreshToken t SET t.revokedAt = :now, t.revokeReason = :reason
            WHERE t.userId = :userId AND t.revokedAt IS NULL AND t.familyId <> :keepFamilyId
            """)
    int revokeAllOfUserExceptFamily(@Param("userId") Long userId, @Param("keepFamilyId") UUID keepFamilyId,
                                    @Param("now") LocalDateTime now, @Param("reason") RefreshTokenRevokeReason reason);

    // 만료된 토큰을 limit건씩 지운다. 재발급 중인 행은 건너뛴다
    @Transactional
    @Modifying
    @Query(value = """
            DELETE FROM refresh_tokens
            WHERE id IN (
                SELECT id FROM refresh_tokens
                WHERE expires_at < :before
                ORDER BY expires_at
                LIMIT :limit
                FOR UPDATE SKIP LOCKED)
            """, nativeQuery = true)
    int deleteExpiredBefore(@Param("before") LocalDateTime before, @Param("limit") int limit);
}
