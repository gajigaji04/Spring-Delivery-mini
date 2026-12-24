package com.sparta.springdeliverymini.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import com.sparta.springdeliverymini.dto.OrderCreateRequest;
import com.sparta.springdeliverymini.dto.OrderDetailResponse;
import com.sparta.springdeliverymini.dto.OrderItemRequest;
import com.sparta.springdeliverymini.dto.OrderRejectReasonResponse;
import com.sparta.springdeliverymini.dto.OrderResponse;
import com.sparta.springdeliverymini.dto.KeysetQuery;
import com.sparta.springdeliverymini.dto.PageQuery;
import com.sparta.springdeliverymini.entity.*;
import com.sparta.springdeliverymini.event.OutboxEventRecorder;
import com.sparta.springdeliverymini.exception.ApiException;
import com.sparta.springdeliverymini.exception.ErrorCode;
import com.sparta.springdeliverymini.exception.InvalidOrderStatusException;
import com.sparta.springdeliverymini.exception.InvalidRejectReasonException;
import com.sparta.springdeliverymini.repository.MenuRepository;
import com.sparta.springdeliverymini.repository.OrderRejectReasonRepository;
import com.sparta.springdeliverymini.repository.OrderRepository;
import com.sparta.springdeliverymini.repository.PaymentRepository;
import com.sparta.springdeliverymini.repository.UserRepository;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.domain.SliceImpl;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Optional;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Slf4j
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class OrderService {

    private static final Pattern IDEMPOTENCY_KEY = Pattern.compile("[A-Za-z0-9_-]{1,64}");

    private final OrderRepository orderRepository;
    private final MenuRepository menuRepository;
    private final UserRepository userRepository;
    private final StoreService storeService;
    private final PaymentRepository paymentRepository;
    private final Clock clock;
    private final OutboxEventRecorder outboxEventRecorder;
    private final PgCancelService pgCancelService;
    private final OrderRejectReasonRepository rejectReasonRepository;

    public Slice<OrderResponse> getOrders(String username, PageQuery pageQuery) {
        User currentUser = userRepository.findByUsername(username)
                .orElseThrow(() ->
                        new ApiException(
                                HttpStatus.UNAUTHORIZED,
                                "존재하지 않는 회원입니다."
                        )
                );

        if (currentUser.getRole() == Role.CUSTOMER) {
            return orderRepository.findAllByUserId(currentUser.getId(), pageQuery.toPageable(OrderRepository.NEWEST_FIRST))
                    .map(OrderResponse::from);
        }

        if (currentUser.getRole() == Role.OWNER) {
            return orderRepository.findAllByStoreOwnerId(currentUser.getId(), pageQuery.toPageable(OrderRepository.NEWEST_FIRST))
                    .map(OrderResponse::from);
        }

        return new SliceImpl<>(List.of());
    }

    // afterId가 0이면 처음부터, 아니면 그 주문 다음부터 조회한다. 없는 주문 id면 위치를 알 수 없어 400
    public Slice<OrderResponse> getOrdersAfter(String username, KeysetQuery keysetQuery) {
        User currentUser = userRepository.findByUsername(username)
                .orElseThrow(() ->
                        new ApiException(
                                HttpStatus.UNAUTHORIZED,
                                "존재하지 않는 회원입니다."
                        )
                );

        if (currentUser.getRole() != Role.CUSTOMER && currentUser.getRole() != Role.OWNER) {
            return new SliceImpl<>(List.of());
        }
        boolean customer = currentUser.getRole() == Role.CUSTOMER;
        Pageable pageable = keysetQuery.toPageable(OrderRepository.NEWEST_FIRST);

        if (keysetQuery.fromStart()) {
            Slice<Order> first = customer
                    ? orderRepository.findAllByUserId(currentUser.getId(), pageable)
                    : orderRepository.findAllByStoreOwnerId(currentUser.getId(), pageable);
            return first.map(OrderResponse::from);
        }

        LocalDateTime cursorAt = orderRepository.findCreatedAtById(keysetQuery.afterId())
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "afterId: 없는 주문입니다."));
        Slice<Order> next = customer
                ? orderRepository.findAllByUserIdBefore(currentUser.getId(), cursorAt, keysetQuery.afterId(), pageable)
                : orderRepository.findAllByStoreOwnerIdBefore(currentUser.getId(), cursorAt, keysetQuery.afterId(), pageable);
        return next.map(OrderResponse::from);
    }

    // 역할과 소유권은 토큰이 아니라 DB 기준으로 확인한다
    public OrderDetailResponse getOrder(Long orderId, String username) {
        User currentUser = userRepository.findByUsername(username)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "존재하지 않는 회원입니다."));

        // 토큰을 발급한 뒤 역할이 바뀌었을 수 있어 다시 확인한다
        if (currentUser.getRole() != Role.CUSTOMER && currentUser.getRole() != Role.OWNER) {
            throw new ApiException(HttpStatus.FORBIDDEN, "CUSTOMER 또는 OWNER만 주문을 조회할 수 있습니다.");
        }

        Order order = orderRepository.findDetailById(orderId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ErrorCode.ORDER_NOT_FOUND, "주문이 없습니다."));

        boolean accessible = currentUser.getRole() == Role.CUSTOMER
                ? order.getUser().getId().equals(currentUser.getId())
                : order.getStore().isOwnedBy(currentUser);
        if (!accessible) {
            throw new ApiException(HttpStatus.FORBIDDEN, "본인 주문 또는 본인 매장에 들어온 주문만 조회할 수 있습니다.");
        }

        // 결제 전이거나 결제 없이 취소된 주문은 결제가 없다
        Payment payment = paymentRepository.findByOrderId(order.getId()).orElse(null);
        return OrderDetailResponse.of(order, payment);
    }

    public Slice<OrderResponse> getStoreOrders(Long storeId, String username, PageQuery pageQuery) {
        User currentUser = userRepository.findByUsername(username)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "존재하지 않는 회원입니다."));

        // 토큰을 발급한 뒤 역할이 바뀌었을 수 있어 다시 확인한다
        if (currentUser.getRole() != Role.OWNER) {
            throw new ApiException(HttpStatus.FORBIDDEN, "OWNER만 매장 주문을 조회할 수 있습니다.");
        }

        Store store = storeService.getOwnedStore(storeId, currentUser);

        // 사장님 화면이 앞 페이지만 받아도 최근 주문이 빠지지 않도록 최신순으로 준다
        return orderRepository.findAllByStoreId(store.getId(), pageQuery.toPageable(OrderRepository.NEWEST_FIRST))
                .map(OrderResponse::from);
    }

    // replayed는 같은 키로 이미 만든 주문을 돌려준 경우
    public record CreatedOrder(OrderResponse order, boolean replayed) {
    }

    @Transactional
    public OrderResponse createOrder(OrderCreateRequest request, String username) {
        return createOrder(request, username, null).order();
    }

    // 같은 회원이 같은 idempotencyKey로 다시 보내면 이미 만든 주문을 돌려준다
    @Transactional
    public CreatedOrder createOrder(OrderCreateRequest request, String username, String idempotencyKey) {
        User customer = userRepository.findByUsername(username)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "존재하지 않는 회원입니다."));

        // 주문한 뒤 메뉴가 삭제돼도 재시도는 성공해야 하므로 메뉴보다 먼저 확인한다
        String requestHash = null;
        if (idempotencyKey != null) {
            requireValidKey(idempotencyKey);
            requestHash = OrderRequestHash.of(request);
            orderRepository.lockRequest("order:" + customer.getId() + ":" + idempotencyKey);
            Optional<Order> existing = orderRepository.findByUserIdAndIdempotencyKey(customer.getId(), idempotencyKey);
            if (existing.isPresent()) {
                if (!existing.get().getRequestHash().equals(requestHash)) {
                    throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, ErrorCode.IDEMPOTENCY_KEY_REUSED,
                            "같은 Idempotency-Key로 다른 주문을 보낼 수 없습니다.");
                }
                return new CreatedOrder(OrderResponse.from(existing.get()), true);
            }
        }

        List<Long> menuIds = request.items().stream().map(OrderItemRequest::menuId).toList();
        Set<Long> distinctMenuIds = new HashSet<>(menuIds);
        if (distinctMenuIds.size() != menuIds.size()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.DUPLICATE_ORDER_ITEM, "같은 메뉴는 한 항목으로 합쳐서 주문해주세요.");
        }

        // 하나라도 없거나 삭제된 메뉴면 404
        Map<Long, Menu> menus = menuRepository.findAllByIdInAndDeletedFalse(distinctMenuIds).stream()
                .collect(Collectors.toMap(Menu::getId, Function.identity()));
        if (menus.size() != distinctMenuIds.size()) {
            throw new ApiException(HttpStatus.NOT_FOUND, ErrorCode.MENU_NOT_FOUND, "메뉴가 없습니다.");
        }

        // 주문의 매장은 요청으로 받지 않고 메뉴의 매장으로 정한다
        Store store = menus.get(menuIds.get(0)).getStore();
        boolean sameStore = menus.values().stream()
                .allMatch(menu -> menu.getStore().getId().equals(store.getId()));
        if (!sameStore) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.MIXED_STORE_ORDER, "한 주문에는 같은 매장의 메뉴만 담을 수 있습니다.");
        }

        // 총액은 addItem에서 계산한다. long 범위를 넘거나 주소 형식이 틀리면 400
        DeliveryAddress address = new DeliveryAddress(request.zipCode(), request.roadAddress(), request.detailAddress());
        Order order = new Order(customer, store, address, request.deliveryRequest(), OrderStatus.ORDER_REQUEST);
        try {
            for (OrderItemRequest item : request.items()) {
                order.addItem(menus.get(item.menuId()), item.quantity());
            }
        } catch (ArithmeticException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.ORDER_AMOUNT_TOO_LARGE, "주문 금액이 너무 큽니다. 수량을 줄여주세요.");
        }

        if (idempotencyKey != null) {
            order.identifyRequest(idempotencyKey, requestHash);
        }
        return new CreatedOrder(OrderResponse.from(orderRepository.save(order)), false);
    }

    private static void requireValidKey(String idempotencyKey) {
        if (!IDEMPOTENCY_KEY.matcher(idempotencyKey).matches()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.INVALID_IDEMPOTENCY_KEY,
                    "Idempotency-Key는 영문·숫자·'-'·'_'로 1~64자여야 합니다.");
        }
    }

    @Transactional
    public void cancelOrder(Long id, String username) {
        User currentUser = userRepository.findByUsername(username)
                .orElseThrow(() ->
                        new ApiException(
                                HttpStatus.UNAUTHORIZED,
                                "존재하지 않는 회원입니다."
                        )
                );

        if (currentUser.getRole() != Role.CUSTOMER) {
            throw new ApiException(
                    HttpStatus.FORBIDDEN,
                    "CUSTOMER만 주문을 취소할 수 있습니다."
            );
        }

        // 사장님이 동시에 수락해도 한쪽만 성공하도록 주문 행을 잠근다
        Order order = orderRepository.findByIdForUpdate(id)
                .orElseThrow(() ->
                        new ApiException(
                                HttpStatus.NOT_FOUND,
                                ErrorCode.ORDER_NOT_FOUND,
                                "주문이 없습니다."
                        )
                );

        if (!order.getUser().getId().equals(currentUser.getId())) {
            throw new ApiException(
                    HttpStatus.FORBIDDEN,
                    "본인의 주문만 취소할 수 있습니다."
            );
        }

        // 결제를 함께 취소해야 하는지 상태가 바뀌기 전에 확인한다
        boolean paid = order.getStatus() == OrderStatus.PAYMENT_COMPLETED;
        order.cancel();

        if (paid) {
            Payment payment = cancelPayment(order, "고객 주문 취소");
            // 결제 전 주문은 사장님에게 보이지 않았으므로 알리지 않는다
            outboxEventRecorder.orderCancelled(payment);
        }
    }

    // 관리자가 공통코드에서 숨긴 사유는 빠진다
    public List<OrderRejectReasonResponse> getRejectReasons() {
        return rejectReasonRepository.findEnabled();
    }

    @Transactional
    public void rejectOrder(Long id, String username, String reasonCode, String detail) {
        Order order = lockOwnedOrder(id, username);

        // 사유 이름은 요청 값이 아니라 공통코드에서 읽는다
        OrderRejectReasonResponse reason = rejectReasonRepository.findEnabled().stream()
                .filter(r -> r.code().equals(reasonCode))
                .findFirst()
                .orElseThrow(() -> new InvalidRejectReasonException("선택할 수 없는 거절 사유입니다. 사유 목록을 다시 확인해주세요."));

        order.reject(new OrderRejection(reason.code(), reason.name(), detail, LocalDateTime.now(clock)));

        // 사장님이 직접 쓴 설명은 PG로 보내지 않는다
        Payment payment = cancelPayment(order, "매장 주문 거절");
        outboxEventRecorder.orderRejected(payment);
    }

    private Payment cancelPayment(Order order, String pgReason) {
        Payment payment = paymentRepository.findByOrderId(order.getId())
                .orElseThrow(() -> new IllegalStateException("결제완료 주문에 결제 내역이 없습니다: " + order.getId()));
        PaymentStatus before = payment.getStatus();
        payment.cancel(LocalDateTime.now(clock));
        log.info("결제 취소 paymentId={}, orderId={}, amount={}, status={}->{}, reason={}",
                payment.getId(), order.getId(), payment.getAmount(), before, payment.getStatus(), pgReason);

        // 토스 호출은 커밋된 뒤에 한다. 커밋이 실패했는데 돈만 돌려주는 일을 막고, 주문 행을 잠근 채 기다리지 않기 위해서다
        if (payment.isGatewayPayment()) {
            pgCancelService.requestCancel(payment, pgReason);
        }
        return payment;
    }

    @Transactional
    public void statusOrder(
            Long id,
            String username,
            OrderStatus newStatus
    ) {
        Order order = lockOwnedOrder(id, username);

        // 지금 상태에서 바꿀 수 있는지는 Order가 확인한다
        switch (newStatus) {
            case ORDER_ACCEPTED -> order.accept();
            case COOKING -> order.startCooking();
            case DELIVERING -> order.startDelivery();
            case DELIVERY_COMPLETED -> {
                order.complete(LocalDateTime.now(clock));
                outboxEventRecorder.deliveryCompleted(order);
            }
            default -> throw new InvalidOrderStatusException("허용되지 않는 주문 상태 변경입니다.");
        }
    }

    private Order lockOwnedOrder(Long id, String username) {
        User currentUser = userRepository.findByUsername(username)
                .orElseThrow(() ->
                        new ApiException(
                                HttpStatus.UNAUTHORIZED,
                                "존재하지 않는 회원입니다."
                        )
                );

        if (currentUser.getRole() != Role.OWNER) {
            throw new ApiException(
                    HttpStatus.FORBIDDEN,
                    "OWNER만 주문을 처리할 수 있습니다."
            );
        }

        // 고객 취소와 동시에 들어와도 한쪽만 성공하도록 주문 행을 잠근다
        Order order = orderRepository.findByIdForUpdate(id)
                .orElseThrow(() ->
                        new ApiException(
                                HttpStatus.NOT_FOUND,
                                ErrorCode.ORDER_NOT_FOUND,
                                "주문이 없습니다."
                        )
                );

        if (!order.getStore().isOwnedBy(currentUser)) {
            throw new ApiException(
                    HttpStatus.FORBIDDEN,
                    "본인 매장에 들어온 주문만 처리할 수 있습니다."
            );
        }
        return order;
    }
}
