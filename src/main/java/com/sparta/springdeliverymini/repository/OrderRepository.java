package com.sparta.springdeliverymini.repository;

import com.sparta.springdeliverymini.entity.Order;
import com.sparta.springdeliverymini.entity.OrderStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.Optional;

public interface OrderRepository extends JpaRepository<Order, Long> {
    // 최신 주문이 위. 데모 데이터는 지난 주문을 나중에 넣어서 id 순서와 주문 시각 순서가 다를 수 있다.
    // 주문 시각이 같으면 id로 갈라 페이지 사이에 중복이나 누락이 없게 한다
    Sort NEWEST_FIRST = Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.DESC, "id"));

    // 주문 항목까지 fetch join하면 페이징을 메모리에서 하게 되므로 매장만 함께 조회하고, 항목은 Order의 @BatchSize로 읽는다

    // 인덱스 idx_orders_user_id_created_at_id
    @EntityGraph(attributePaths = "store")
    Slice<Order> findAllByUserId(Long userId, Pageable pageable);

    @EntityGraph(attributePaths = "store")
    Slice<Order> findAllByStoreOwnerId(Long ownerId, Pageable pageable);

    // 커서 주문보다 뒤에 오는 주문만 읽어 몇 번째 페이지든 응답 시간이 일정하다.
    // 커서는 위치로만 쓰므로 본인 주문이 아니어도 된다
    String BEFORE_CURSOR = "(o.createdAt < :createdAt OR (o.createdAt = :createdAt AND o.id < :id))";

    @EntityGraph(attributePaths = "store")
    @Query("SELECT o FROM Order o WHERE o.user.id = :userId AND " + BEFORE_CURSOR)
    Slice<Order> findAllByUserIdBefore(@Param("userId") Long userId, @Param("createdAt") LocalDateTime createdAt,
                                       @Param("id") Long id, Pageable pageable);

    // 매장 조인 때문에 인덱스로 개선되지 않는다 (docs/performance.md 6장)
    @EntityGraph(attributePaths = "store")
    @Query("SELECT o FROM Order o WHERE o.store.owner.id = :ownerId AND " + BEFORE_CURSOR)
    Slice<Order> findAllByStoreOwnerIdBefore(@Param("ownerId") Long ownerId, @Param("createdAt") LocalDateTime createdAt,
                                             @Param("id") Long id, Pageable pageable);

    // 커서 주문의 주문 시각만 읽는다
    @Query("SELECT o.createdAt FROM Order o WHERE o.id = :id")
    Optional<LocalDateTime> findCreatedAtById(@Param("id") Long id);

    // 소유권은 Service에서 먼저 확인한다
    Slice<Order> findAllByStoreId(Long storeId, Pageable pageable);

    // 한 건만 읽으므로 항목까지 fetch join해도 페이징 문제가 없다
    @Query("SELECT o FROM Order o JOIN FETCH o.store LEFT JOIN FETCH o.orderItems WHERE o.id = :id")
    Optional<Order> findDetailById(@Param("id") Long id);

    // 결제, 취소, 수락이 같은 주문에 동시에 들어와도 한 번에 하나씩 처리한다
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM Order o WHERE o.id = :id")
    Optional<Order> findByIdForUpdate(@Param("id") Long id);

    // 진행 중인 주문이 있는 고객은 사장님으로 전환하지 않는다. 전환하면 고객 API를 쓸 수 없어 그 주문을 취소할 수 없다
    boolean existsByUserIdAndStatusIn(Long userId, Collection<OrderStatus> statuses);

    // 아직 행이 없어 FOR UPDATE로 잠글 수 없고, UNIQUE 위반이 나면 트랜잭션을 이어서 쓸 수 없다.
    // 그래서 넣기 전에 같은 키의 요청을 한 줄로 세운다
    @Query(value = "SELECT CAST(pg_advisory_xact_lock(hashtextextended(:name, 0)) AS text)", nativeQuery = true)
    String lockRequest(@Param("name") String name);

    @EntityGraph(attributePaths = "store")
    Optional<Order> findByUserIdAndIdempotencyKey(Long userId, String idempotencyKey);
}
