package com.sparta.springdeliverymini.repository;

import com.sparta.springdeliverymini.entity.OwnerApplication;
import com.sparta.springdeliverymini.entity.OwnerApplicationStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.Optional;

public interface OwnerApplicationRepository extends JpaRepository<OwnerApplication, Long> {

    // 중복 신청을 알기 쉬운 메시지로 알려 주기 위한 확인이고, 최종으로는 UNIQUE가 막는다
    boolean existsByUserIdAndStatus(Long userId, OwnerApplicationStatus status);

    Optional<OwnerApplication> findFirstByUserIdOrderByIdDesc(Long userId);

    // 응답에 신청자와 처리자 아이디가 들어가므로 함께 조회한다
    @EntityGraph(attributePaths = {"user", "decidedBy"})
    Slice<OwnerApplication> findAllByStatus(OwnerApplicationStatus status, Pageable pageable);

    // 데모 관리자용
    @EntityGraph(attributePaths = {"user", "decidedBy"})
    Slice<OwnerApplication> findAllByStatusAndUserUsernameIn(OwnerApplicationStatus status, Collection<String> usernames,
                                                             Pageable pageable);

    // 승인과 거절이 동시에 와도 한쪽만 성공하도록 행을 잠근다
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM OwnerApplication a WHERE a.id = :id")
    Optional<OwnerApplication> findByIdForUpdate(@Param("id") Long id);
}
