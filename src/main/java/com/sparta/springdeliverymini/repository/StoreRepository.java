package com.sparta.springdeliverymini.repository;

import com.sparta.springdeliverymini.entity.Store;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface
StoreRepository extends JpaRepository<Store, Long> {

    // findAll(Pageable)은 전체 개수까지 세므로 Slice로 따로 만든다
    Slice<Store> findAllBy(Pageable pageable);

    List<Store> findAllByOwnerId(Long ownerId);

    // 내 정보 응답에는 id만 필요하다
    @Query("SELECT s.id FROM Store s WHERE s.owner.id = :ownerId ORDER BY s.id")
    List<Long> findIdsByOwnerId(@Param("ownerId") Long ownerId);

    // 같은 매장을 동시에 집계하면 같은 환불과 이월을 함께 읽게 되므로 행을 잠근다. 수수료율과 가게 정보를 바꿀 때도 쓴다
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM Store s WHERE s.id = :id")
    Optional<Store> findByIdForUpdate(@Param("id") Long id);
}
