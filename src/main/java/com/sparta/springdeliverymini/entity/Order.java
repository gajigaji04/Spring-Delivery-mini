package com.sparta.springdeliverymini.entity;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import com.sparta.springdeliverymini.exception.ErrorCode;
import com.sparta.springdeliverymini.exception.InvalidDeliveryRequestException;
import com.sparta.springdeliverymini.exception.InvalidOrderStatusException;
import jakarta.persistence.*;
import org.hibernate.annotations.BatchSize;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;

@Entity
@Table(name = "orders")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Order extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    // 매장별 조회와 소유권 확인에 메뉴를 거치지 않도록 직접 저장한다
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "store_id", nullable = false)
    private Store store;

    // 항목은 addItem()으로만 추가한다.
    // 목록 조회의 N+1을 막기 위해 한 페이지(최대 100건)의 항목을 한 번에 읽는다
    @BatchSize(size = 100)
    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<OrderItem> orderItems = new ArrayList<>();

    @Column(nullable = false)
    private long totalPrice;

    // 도로명과 상세 주소를 합친 한 줄. V18 이전 주문은 이 값만 있다
    @Column(nullable = false)
    private String deliveryAddress;

    // V18 이전 주문은 null. 한 줄 주소를 안전하게 나눌 수 없어 채우지 않았다
    @Embedded
    private DeliveryAddress address;

    // 주문할 때 한 번만 정한다
    @Column(length = DELIVERY_REQUEST_MAX)
    private String deliveryRequest;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private OrderStatus status;

    // 정산 날짜를 나누는 기준. updated_at은 다른 값이 바뀌어도 움직여서 쓸 수 없다
    private LocalDateTime deliveredAt;

    // 사장님이 거절한 주문만 있다. 고객 취소는 null
    @Embedded
    private OrderRejection rejection;

    // 키 없이 만든 주문은 null. (user_id, idempotency_key) UNIQUE가 중복을 막는다
    @Column(length = 64, updatable = false)
    private String idempotencyKey;

    // 같은 키로 다른 주문이 왔는지 확인하는 요청 본문의 해시
    @Column(length = 64, updatable = false)
    private String requestHash;

    public static final int DELIVERY_REQUEST_MAX = 100;
    private static final Pattern CONTROL_CHARS = Pattern.compile("\\p{Cntrl}");

    public Order(
            User user,
            Store store,
            DeliveryAddress address,
            OrderStatus status
    ) {
        this(user, store, address, null, status);
    }

    // 줄바꿈이 들어오면 사장님 주문 티켓이 깨지므로 제어 문자를 막는다
    public Order(
            User user,
            Store store,
            DeliveryAddress address,
            String deliveryRequest,
            OrderStatus status
    ) {
        if (address == null) {
            throw new IllegalArgumentException("배송 주소가 필요합니다.");
        }
        this.user = user;
        this.store = store;
        this.address = address;
        this.deliveryAddress = address.fullAddress();
        this.deliveryRequest = normalizeDeliveryRequest(deliveryRequest);
        this.status = status;
    }

    private static String normalizeDeliveryRequest(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.strip();
        if (trimmed.length() > DELIVERY_REQUEST_MAX) {
            throw new InvalidDeliveryRequestException("배달 요청사항은 " + DELIVERY_REQUEST_MAX + "자 이하여야 합니다.");
        }
        if (CONTROL_CHARS.matcher(trimmed).find()) {
            throw new InvalidDeliveryRequestException("배달 요청사항에 줄바꿈 등 사용할 수 없는 문자가 있습니다.");
        }
        return trimmed;
    }

    // 저장하기 전에 한 번만 부른다
    public void identifyRequest(String idempotencyKey, String requestHash) {
        if (id != null || this.idempotencyKey != null) {
            throw new IllegalStateException("요청 키는 주문을 저장하기 전에 한 번만 정할 수 있습니다.");
        }
        if (idempotencyKey == null || requestHash == null) {
            throw new IllegalArgumentException("요청 키와 요청 해시가 모두 필요합니다.");
        }
        this.idempotencyKey = idempotencyKey;
        this.requestHash = requestHash;
    }

    // Service가 먼저 검증하므로 여기서 나는 IllegalArgumentException은 코드 오류다.
    // 총액이 long 범위를 넘으면 항목과 총액을 바꾸지 않고 ArithmeticException을 던진다
    public void addItem(Menu menu, int quantity) {
        if (quantity < 1) {
            throw new IllegalArgumentException("수량은 1개 이상이어야 합니다.");
        }
        if (!isSameEntity(menu.getStore(), store)) {
            throw new IllegalArgumentException("주문한 매장의 메뉴만 담을 수 있습니다.");
        }
        if (orderItems.stream().anyMatch(item -> isSameEntity(item.getMenu(), menu))) {
            throw new IllegalArgumentException("이미 담긴 메뉴입니다.");
        }

        OrderItem item = new OrderItem(this, menu, quantity);
        long newTotal = Math.addExact(totalPrice, item.getLinePrice());
        orderItems.add(item);
        totalPrice = newTotal;
    }

    public List<OrderItem> getOrderItems() {
        return Collections.unmodifiableList(orderItems);
    }

    // 저장 전에는 id가 없어 같은 객체인지로 비교한다
    private static boolean isSameEntity(Object a, Object b) {
        if (a == b) {
            return true;
        }
        Long idA = idOf(a);
        return idA != null && idA.equals(idOf(b));
    }

    private static Long idOf(Object entity) {
        return switch (entity) {
            case Store s -> s.getId();
            case Menu m -> m.getId();
            case null, default -> null;
        };
    }

    // 상태 전이 규칙은 아래 메서드에만 둔다. 권한과 본인 확인은 Service가 한다

    // 매장이 수락한 뒤에는 준비를 시작했으므로 취소할 수 없다.
    // 결제 취소는 OrderService가 같은 트랜잭션에서 처리한다
    public void cancel() {
        if (this.status == OrderStatus.ORDER_CANCELLED) {
            throw new InvalidOrderStatusException(ErrorCode.ORDER_ALREADY_CANCELLED, "이미 취소된 주문입니다.");
        }
        if (this.status != OrderStatus.ORDER_REQUEST && this.status != OrderStatus.PAYMENT_COMPLETED) {
            throw new InvalidOrderStatusException(ErrorCode.ORDER_NOT_CANCELLABLE,
                    "주문수락 전(주문요청·결제완료) 상태에서만 주문을 취소할 수 있습니다.");
        }
        this.status = OrderStatus.ORDER_CANCELLED;
    }

    // 중복 결제와 취소된 주문은 화면 안내가 달라 code를 나눈다
    public void pay() {
        requirePayable();
        this.status = OrderStatus.PAYMENT_COMPLETED;
    }

    // 토스 승인을 부르기 전에 확인해 결제할 수 없는 주문이 청구되지 않게 한다
    public void requirePayable() {
        if (this.status == OrderStatus.ORDER_CANCELLED) {
            throw new InvalidOrderStatusException(ErrorCode.ORDER_ALREADY_CANCELLED, "취소된 주문은 결제할 수 없습니다.");
        }
        if (this.status != OrderStatus.ORDER_REQUEST) {
            throw new InvalidOrderStatusException(ErrorCode.ORDER_ALREADY_PAID, "이미 결제된 주문입니다.");
        }
    }

    public void accept() {
        advance(OrderStatus.PAYMENT_COMPLETED, OrderStatus.ORDER_ACCEPTED);
    }

    public void startCooking() {
        advance(OrderStatus.ORDER_ACCEPTED, OrderStatus.COOKING);
    }

    public void startDelivery() {
        advance(OrderStatus.COOKING, OrderStatus.DELIVERING);
    }

    // 바로 앞 단계에서만 넘어갈 수 있다
    private void advance(OrderStatus from, OrderStatus to) {
        validateNotDelivered();
        if (this.status != from) {
            throw new InvalidOrderStatusException("허용되지 않는 주문 상태 변경입니다.");
        }
        this.status = to;
    }

    // 수락하기 전에만 거절할 수 있다. 결제 취소는 OrderService가 같은 트랜잭션에서 처리한다
    public void reject(OrderRejection rejection) {
        if (rejection == null) {
            throw new IllegalArgumentException("거절 기록이 필요합니다.");
        }
        if (this.status == OrderStatus.ORDER_CANCELLED) {
            throw new InvalidOrderStatusException(ErrorCode.ORDER_ALREADY_CANCELLED, "이미 취소된 주문입니다.");
        }
        if (this.status != OrderStatus.PAYMENT_COMPLETED) {
            throw new InvalidOrderStatusException("수락 대기(결제완료) 상태의 주문만 거절할 수 있습니다.");
        }
        this.status = OrderStatus.ORDER_CANCELLED;
        this.rejection = rejection;
    }

    // 배달 중인 주문만 완료할 수 있다
    public void complete(LocalDateTime deliveredAt) {
        if (deliveredAt == null) {
            throw new IllegalArgumentException("배달완료 시각이 필요합니다.");
        }
        advance(OrderStatus.DELIVERING, OrderStatus.DELIVERY_COMPLETED);
        this.deliveredAt = deliveredAt;
    }

    private void validateNotDelivered() {
        if (this.status == OrderStatus.DELIVERY_COMPLETED) {
            throw new InvalidOrderStatusException("이미 배달완료된 주문은 상태를 변경할 수 없습니다.");
        }
    }
}
