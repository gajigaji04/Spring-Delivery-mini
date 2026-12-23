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
@RequiredArgsConstructor // final 필드를 받는 생성자 자동 생성 (생성자 주입)
public class OrderService {

    private static final Pattern IDEMPOTENCY_KEY = Pattern.compile("[A-Za-z0-9_-]{1,64}");

    private final OrderRepository orderRepository;
    private final MenuRepository menuRepository;
    private final UserRepository userRepository;
    private final StoreService storeService;
    private final PaymentRepository paymentRepository;
    private final Clock clock; // 배달완료·결제 취소 시각 기준 (config.TimeConfig, Asia/Seoul)
    private final OutboxEventRecorder outboxEventRecorder; // 배달완료 이벤트 (#42)
    private final PgCancelService pgCancelService; // 토스 결제 취소 요청 (V20)
    private final OrderRejectReasonRepository rejectReasonRepository; // 거절 사유 공통코드 (V27)

    // 주문 목록 조회 — 페이지 단위, id 오름차순 (#40)
    public Slice<OrderResponse> getOrders(String username, PageQuery pageQuery) {
        // 1. 현재 로그인한 사용자 찾기
        User currentUser = userRepository.findByUsername(username)
                .orElseThrow(() ->
                        new ApiException(
                                HttpStatus.UNAUTHORIZED,
                                "존재하지 않는 회원입니다."
                        )
                );

        // 2. CUSTOMER는 본인의 주문만 조회
        if (currentUser.getRole() == Role.CUSTOMER) {
            return orderRepository.findAllByUserId(currentUser.getId(), pageQuery.toPageable(OrderRepository.NEWEST_FIRST))
                    .map(OrderResponse::from);
        }

        // 3. OWNER는 본인의 모든 매장에 들어온 주문만 조회
        if (currentUser.getRole() == Role.OWNER) {
            return orderRepository.findAllByStoreOwnerId(currentUser.getId(), pageQuery.toPageable(OrderRepository.NEWEST_FIRST))
                    .map(OrderResponse::from);
        }

        return new SliceImpl<>(List.of());
    }

    // 주문 목록 조회 — keyset 페이징 (#54, ?afterId=)
    // 조회 대상·권한·정렬(최신 주문이 위, #98)은 getOrders와 같고, 위치만 OFFSET 대신 마지막으로 받은 주문으로 지정
    // afterId = 0이면 처음부터, 그 외에는 그 주문의 (주문 시각, id) 다음부터. 없는 주문 id면 위치를 정할 수 없어 400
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

    // 주문 단건 조회 (#62) — CUSTOMER는 본인 주문, OWNER는 본인 매장에 들어온 주문만
    // 역할·소유권은 토큰이 아니라 DB의 회원·주문 기준으로 판단 (결제 단건 조회 #53과 같은 순서: 404 → 403)
    // 쿼리: 회원 1 + 주문·매장·항목 1 + 결제 1 = 3번 (항목 수와 무관)
    public OrderDetailResponse getOrder(Long orderId, String username) {

        // 토큰은 유효하지만 그 사이 회원이 삭제된 경우 → 401
        User currentUser = userRepository.findByUsername(username)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "존재하지 않는 회원입니다."));

        // SecurityConfig에서 1차로 막지만(ADMIN 403), 토큰 발급 후 역할이 바뀐 경우까지 대비
        if (currentUser.getRole() != Role.CUSTOMER && currentUser.getRole() != Role.OWNER) {
            throw new ApiException(HttpStatus.FORBIDDEN, "CUSTOMER 또는 OWNER만 주문을 조회할 수 있습니다.");
        }

        Order order = orderRepository.findDetailById(orderId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ErrorCode.ORDER_NOT_FOUND, "주문이 없습니다."));

        // CUSTOMER: 주문자 본인인지 / OWNER: 주문이 들어간 매장의 주인인지 → 아니면 403
        boolean accessible = currentUser.getRole() == Role.CUSTOMER
                ? order.getUser().getId().equals(currentUser.getId())
                : order.getStore().isOwnedBy(currentUser);
        if (!accessible) {
            throw new ApiException(HttpStatus.FORBIDDEN, "본인 주문 또는 본인 매장에 들어온 주문만 조회할 수 있습니다.");
        }

        // 결제 전·결제 없이 취소된 주문은 결제가 없음 → payment: null
        Payment payment = paymentRepository.findByOrderId(order.getId()).orElse(null);
        return OrderDetailResponse.of(order, payment);
    }

    // 매장별 주문 조회 — 본인 매장의 주문만 조회 가능
    public Slice<OrderResponse> getStoreOrders(Long storeId, String username, PageQuery pageQuery) {
        // 1. 현재 로그인한 사용자 찾기
        // 토큰은 유효하지만 그 사이 회원이 삭제된 경우 → 401
        User currentUser = userRepository.findByUsername(username)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "존재하지 않는 회원입니다."));

        // 2. OWNER인지 확인 (SecurityConfig에서도 막지만, 토큰 발급 후 역할 변경에 대비해 한 번 더 확인)
        if (currentUser.getRole() != Role.OWNER) {
            throw new ApiException(HttpStatus.FORBIDDEN, "OWNER만 매장 주문을 조회할 수 있습니다.");
        }

        // 3. 매장 소유권 확인 — 매장이 없으면 404, 다른 OWNER의 매장이면 403
        Store store = storeService.getOwnedStore(storeId, currentUser);

        // 4. 해당 매장에 들어온 주문 조회 (페이지 단위, 최신 주문이 위 — 사장님 화면이 앞 페이지만 받아도 최근 주문은 빠지지 않음)
        return orderRepository.findAllByStoreId(store.getId(), pageQuery.toPageable(OrderRepository.NEWEST_FIRST))
                .map(OrderResponse::from);
    }

    // replayed: 새로 만들지 않고 같은 키로 이미 만든 주문을 돌려줬는지 (응답 헤더 Idempotent-Replayed)
    public record CreatedOrder(OrderResponse order, boolean replayed) {
    }

    @Transactional
    public OrderResponse createOrder(OrderCreateRequest request, String username) {
        return createOrder(request, username, null).order();
    }

    // idempotencyKey(선택, V28): 같은 회원이 같은 키로 다시 보내면 주문을 새로 만들지 않고 이미 만든 주문을 돌려줌
    @Transactional
    public CreatedOrder createOrder(OrderCreateRequest request, String username, String idempotencyKey) {

        // 1. 주문자는 요청 본문이 아니라 토큰의 아이디로 찾음
        // 토큰은 유효하지만 그 사이 회원이 삭제된 경우 → 401
        User customer = userRepository.findByUsername(username)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "존재하지 않는 회원입니다."));

        // 같은 키의 주문이 이미 있으면 그 주문의 "현재" 상태를 돌려줌 (그 사이 결제·취소됐을 수 있음)
        // 메뉴 확인보다 먼저: 주문한 뒤 메뉴가 삭제돼도 재시도는 이미 만든 주문을 받아야 함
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

        // 2. 같은 메뉴가 여러 항목으로 나뉘어 오면 → 400 (수량으로 합쳐서 요청)
        List<Long> menuIds = request.items().stream().map(OrderItemRequest::menuId).toList();
        Set<Long> distinctMenuIds = new HashSet<>(menuIds);
        if (distinctMenuIds.size() != menuIds.size()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.DUPLICATE_ORDER_ITEM, "같은 메뉴는 한 항목으로 합쳐서 주문해주세요.");
        }

        // 3. 주문할 메뉴를 한 번에 조회
        // 하나라도 없거나 삭제된 메뉴 → 404
        Map<Long, Menu> menus = menuRepository.findAllByIdInAndDeletedFalse(distinctMenuIds).stream()
                .collect(Collectors.toMap(Menu::getId, Function.identity()));
        if (menus.size() != distinctMenuIds.size()) {
            throw new ApiException(HttpStatus.NOT_FOUND, ErrorCode.MENU_NOT_FOUND, "메뉴가 없습니다.");
        }

        // 4. 모든 메뉴가 같은 매장의 메뉴인지 확인 → 다르면 400
        // 주문의 매장은 요청이 아니라 메뉴의 매장으로 정해짐
        Store store = menus.get(menuIds.get(0)).getStore();
        boolean sameStore = menus.values().stream()
                .allMatch(menu -> menu.getStore().getId().equals(store.getId()));
        if (!sameStore) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.MIXED_STORE_ORDER, "한 주문에는 같은 매장의 메뉴만 담을 수 있습니다.");
        }

        // 5. 처음 생성되는 주문은 항상 주문요청 상태
        // 총액 = 항목별 메뉴 가격 × 수량의 합 (Order.addItem에서 계산)
        // 금액은 long(원 단위 정수)으로 계산, long 범위를 넘으면 잘못된 값이 저장되지 않도록 400
        // 배송 주소 형식(우편번호 5자리·길이·제어 문자)은 DeliveryAddress가 검증 → 위반 시 400 INVALID_ADDRESS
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

    // 결제의 Idempotency-Key와 같은 형식 (PaymentIdempotencyService)
    private static void requireValidKey(String idempotencyKey) {
        if (!IDEMPOTENCY_KEY.matcher(idempotencyKey).matches()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.INVALID_IDEMPOTENCY_KEY,
                    "Idempotency-Key는 영문·숫자·'-'·'_'로 1~64자여야 합니다.");
        }
    }

    @Transactional
    public void cancelOrder(Long id, String username) {
        // 1. 현재 로그인한 사용자 조회
        // username으로 User를 찾는다.
        User currentUser = userRepository.findByUsername(username)
                .orElseThrow(() ->
                        new ApiException(
                                HttpStatus.UNAUTHORIZED,
                                "존재하지 않는 회원입니다."
                        )
                );

        // 2. CUSTOMER인지 확인
        // OWNER는 주문 취소 불가 → 403
        if (currentUser.getRole() != Role.CUSTOMER) {
            throw new ApiException(
                    HttpStatus.FORBIDDEN,
                    "CUSTOMER만 주문을 취소할 수 있습니다."
            );
        }

        // 3. 주문 조회 (행 잠금)
        // 주문이 존재하지 않으면 → 404
        // 사장님 수락과 동시에 들어와도 한쪽은 앞 요청이 커밋된 뒤의 상태를 읽음 → 수락된 주문이 취소되는 일 없음
        Order order = orderRepository.findByIdForUpdate(id)
                .orElseThrow(() ->
                        new ApiException(
                                HttpStatus.NOT_FOUND,
                                ErrorCode.ORDER_NOT_FOUND,
                                "주문이 없습니다."
                        )
                );

        // 4. 본인 주문인지 확인
        // 다른 CUSTOMER의 주문이면 → 403
        if (!order.getUser().getId().equals(currentUser.getId())) {
            throw new ApiException(
                    HttpStatus.FORBIDDEN,
                    "본인의 주문만 취소할 수 있습니다."
            );
        }

        // 5. 주문 취소
        // ORDER_REQUEST / PAYMENT_COMPLETED → ORDER_CANCELLED
        // 주문수락 이후 등 다른 상태라면 Order가 예외 → 409
        boolean paid = order.getStatus() == OrderStatus.PAYMENT_COMPLETED;
        order.cancel();

        // 6. 결제완료 주문이면 결제도 함께 취소 (COMPLETED → CANCELLED, 고객 결제액 전액 취소)
        // 배달 전이라 정산 대상이 된 적이 없으므로 정산에는 영향 없음
        // 실패하면 트랜잭션 전체가 롤백되므로 주문 취소도 함께 취소됨
        if (paid) {
            Payment payment = cancelPayment(order, "고객 주문 취소");
            // 사장님 화면에 수락 대기로 남아 있던 주문 → 취소를 알림 (V31)
            // 결제 전 취소는 사장님이 처리할 주문이 아니었으므로 알리지 않음
            outboxEventRecorder.orderCancelled(payment);
        }
    }

    // 고를 수 있는 거절 사유 — 관리자가 공통코드에서 숨긴 사유는 빠짐
    public List<OrderRejectReasonResponse> getRejectReasons() {
        return rejectReasonRepository.findEnabled();
    }

    // 사장님 주문 거절 + 결제 전액 취소 (V27) — PAYMENT_COMPLETED → ORDER_CANCELLED
    @Transactional
    public void rejectOrder(Long id, String username, String reasonCode, String detail) {
        // 1. 본인 매장 주문을 행 잠금으로 조회 → 고객 취소·다른 화면의 수락과 동시에 들어와도 하나만 성공
        Order order = lockOwnedOrder(id, username);

        // 2. 사유는 요청에 적힌 이름이 아니라 DB의 공통코드에서 읽음 → 숨긴 사유·없는 사유면 400
        OrderRejectReasonResponse reason = rejectReasonRepository.findEnabled().stream()
                .filter(r -> r.code().equals(reasonCode))
                .findFirst()
                .orElseThrow(() -> new InvalidRejectReasonException("선택할 수 없는 거절 사유입니다. 사유 목록을 다시 확인해주세요."));

        // 3. 거절 — 수락 대기가 아니면 Order가 예외 → 409
        order.reject(new OrderRejection(reason.code(), reason.name(), detail, LocalDateTime.now(clock)));

        // 4. 결제 전액 취소 + 고객 알림 이벤트 — 하나라도 실패하면 거절까지 함께 롤백
        // PG에 보내는 사유에는 사장님이 쓴 설명을 넣지 않음 (자유 입력을 외부로 보내지 않도록)
        Payment payment = cancelPayment(order, "매장 주문 거절");
        outboxEventRecorder.orderRejected(payment);
    }

    // 배달 전 주문의 결제 전액 취소 — 고객 취소·매장 거절 공통
    // 정산 대상이 된 적이 없으므로 정산에는 영향 없음
    private Payment cancelPayment(Order order, String pgReason) {
        Payment payment = paymentRepository.findByOrderId(order.getId())
                .orElseThrow(() -> new IllegalStateException("결제완료 주문에 결제 내역이 없습니다: " + order.getId()));
        PaymentStatus before = payment.getStatus();
        payment.cancel(LocalDateTime.now(clock));
        // 결제 취소 상태 변경 로그 — 식별자·금액·상태만 기록 (회원 아이디 등 개인정보는 남기지 않음)
        log.info("결제 취소 paymentId={}, orderId={}, amount={}, status={}->{}, reason={}",
                payment.getId(), order.getId(), payment.getAmount(), before, payment.getStatus(), pgReason);

        // 토스를 거친 결제면 토스 결제 취소도 요청 (V20)
        // 토스 호출은 커밋 후 (PgCancelProcessor) — 주문 행 잠금을 쥔 채 외부 응답을 기다리지 않고,
        // 커밋이 실패했는데 돈만 돌려주는 일이 없도록. 실패·시간 초과는 백오프로 재시도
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
        // 1. 본인 매장 주문을 행 잠금으로 조회
        Order order = lockOwnedOrder(id, username);

        // 2. 요청한 상태에 맞는 전이 실행
        // 현재 상태에서 허용되는지는 Order가 확인 (예: 결제 전 주문 수락, 배달완료 주문 변경 → 409)
        switch (newStatus) {
            case ORDER_ACCEPTED -> order.accept();         // PAYMENT_COMPLETED → ORDER_ACCEPTED
            case COOKING -> order.startCooking();          // ORDER_ACCEPTED → COOKING
            case DELIVERING -> order.startDelivery();      // COOKING → DELIVERING
            case DELIVERY_COMPLETED -> {
                order.complete(LocalDateTime.now(clock)); // DELIVERING → DELIVERY_COMPLETED, 배달완료 시각 기록
                // 배달완료 이벤트를 같은 트랜잭션에 저장 (Transactional Outbox, #42) — 상태 전이가 성공한 뒤에만
                outboxEventRecorder.deliveryCompleted(order);
            }
            // OWNER가 요청할 수 없는 상태(주문요청·주문취소·결제완료) → 409
            default -> throw new InvalidOrderStatusException("허용되지 않는 주문 상태 변경입니다.");
        }
    }

    // OWNER 본인 매장의 주문을 행 잠금으로 조회 — 수락·배달완료·거절 공통
    private Order lockOwnedOrder(Long id, String username) {
        // 1. 현재 로그인한 사용자 조회
        // 토큰은 유효하지만 그 사이 회원이 삭제된 경우 → 401
        User currentUser = userRepository.findByUsername(username)
                .orElseThrow(() ->
                        new ApiException(
                                HttpStatus.UNAUTHORIZED,
                                "존재하지 않는 회원입니다."
                        )
                );

        // 2. OWNER인지 확인
        // CUSTOMER는 주문 상태 변경 불가 → 403
        if (currentUser.getRole() != Role.OWNER) {
            throw new ApiException(
                    HttpStatus.FORBIDDEN,
                    "OWNER만 주문을 처리할 수 있습니다."
            );
        }

        // 3. 주문 조회 (행 잠금 — 고객 취소와 동시에 들어와도 한쪽만 성공)
        // 주문이 존재하지 않으면 → 404
        Order order = orderRepository.findByIdForUpdate(id)
                .orElseThrow(() ->
                        new ApiException(
                                HttpStatus.NOT_FOUND,
                                ErrorCode.ORDER_NOT_FOUND,
                                "주문이 없습니다."
                        )
                );

        // 4. 본인 매장에 들어온 주문인지 확인
        // 다른 OWNER의 매장에 들어온 주문이면 → 403
        if (!order.getStore().isOwnedBy(currentUser)) {
            throw new ApiException(
                    HttpStatus.FORBIDDEN,
                    "본인 매장에 들어온 주문만 처리할 수 있습니다."
            );
        }
        return order;
    }
}
