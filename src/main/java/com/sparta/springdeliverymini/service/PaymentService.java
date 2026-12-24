package com.sparta.springdeliverymini.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import com.sparta.springdeliverymini.config.PaymentFeeProperties;
import com.sparta.springdeliverymini.dto.PageQuery;
import com.sparta.springdeliverymini.dto.PaymentRequest;
import com.sparta.springdeliverymini.dto.PaymentResponse;
import com.sparta.springdeliverymini.dto.TossCheckoutResponse;
import com.sparta.springdeliverymini.dto.TossConfirmRequest;
import com.sparta.springdeliverymini.pg.TossPayment;
import com.sparta.springdeliverymini.entity.*;
import com.sparta.springdeliverymini.event.OutboxEventRecorder;
import com.sparta.springdeliverymini.exception.ApiException;
import com.sparta.springdeliverymini.exception.ErrorCode;
import com.sparta.springdeliverymini.repository.OrderRepository;
import com.sparta.springdeliverymini.repository.PaymentAttemptRepository;
import com.sparta.springdeliverymini.repository.PaymentIdempotencyKeyRepository;
import com.sparta.springdeliverymini.repository.PaymentRepository;
import com.sparta.springdeliverymini.repository.UserRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Slice;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class PaymentService {

    private final PaymentRepository paymentRepository;
    private final OrderRepository orderRepository;
    private final UserRepository userRepository;
    private final Clock clock;
    private final PaymentFeeProperties feeProperties;
    private final OutboxEventRecorder outboxEventRecorder;
    private final PaymentIdempotencyKeyRepository idempotencyKeyRepository;
    private final PaymentAttemptRepository paymentAttemptRepository;

    // 토스 주문번호는 order-{주문 id}-{난수 16자리}
    static final String TOSS_ORDER_ID_PREFIX = "order-";
    private static final Pattern TOSS_ORDER_ID_PATTERN = Pattern.compile("order-(\\d{1,19})-[0-9a-f]{16}");
    private static final SecureRandom RANDOM = new SecureRandom();

    // 대사에서 같은 토스 상점의 다른 거래를 걸러 낸다
    static boolean isTossOrderId(String tossOrderId) {
        return tossOrderId != null && TOSS_ORDER_ID_PATTERN.matcher(tossOrderId).matches();
    }

    static Long orderIdOf(String tossOrderId) {
        if (tossOrderId == null) {
            return null;
        }
        Matcher matcher = TOSS_ORDER_ID_PATTERN.matcher(tossOrderId);
        try {
            return matcher.matches() ? Long.valueOf(matcher.group(1)) : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    // response는 결제 직후의 응답
    public record IdempotentPayment(String fingerprint, PaymentResponse response) {
    }

    // Redis 기록이 없거나 Redis가 내려가 있을 때 처음 응답을 돌려주는 근거
    public Optional<IdempotentPayment> findIdempotentPayment(String username, String idempotencyKey) {
        return userRepository.findByUsername(username)
                .flatMap(user -> idempotencyKeyRepository.findByUserIdAndKey(user.getId(), idempotencyKey))
                .map(record -> new IdempotentPayment(
                        record.getFingerprint(), PaymentResponse.atPayment(record.getPayment())));
    }

    // 결제 응답을 못 받은 고객이 다시 결제하기 전에 결과를 확인하는 용도
    public PaymentResponse getPayment(Long paymentId, String username) {
        User currentUser = userRepository.findByUsername(username)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "존재하지 않는 회원입니다."));

        if (currentUser.getRole() != Role.CUSTOMER) {
            throw new ApiException(HttpStatus.FORBIDDEN, "CUSTOMER만 결제를 조회할 수 있습니다.");
        }

        Payment payment = paymentRepository.findWithOrderById(paymentId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ErrorCode.PAYMENT_NOT_FOUND, "결제 내역이 없습니다."));

        // 본인 주문만 결제할 수 있으므로 주문자가 곧 결제자다
        if (!payment.getOrder().getUser().getId().equals(currentUser.getId())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "본인의 결제만 조회할 수 있습니다.");
        }

        return PaymentResponse.from(payment);
    }

    public Slice<PaymentResponse> getMyPayments(String username, PageQuery pageQuery) {
        User currentUser = userRepository.findByUsername(username)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "존재하지 않는 회원입니다."));

        if (currentUser.getRole() != Role.CUSTOMER) {
            throw new ApiException(HttpStatus.FORBIDDEN, "CUSTOMER만 결제를 조회할 수 있습니다.");
        }

        return paymentRepository.findAllByOrderUserId(currentUser.getId(), pageQuery.toPageable())
                .map(PaymentResponse::from);
    }

    @Transactional
    public PaymentResponse pay(PaymentRequest request, String username) {
        return pay(request, username, null, null);
    }

    // idempotencyKey가 있으면 결제와 같은 트랜잭션에 기록한다
    @Transactional
    public PaymentResponse pay(PaymentRequest request, String username, String idempotencyKey, String fingerprint) {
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
                    "CUSTOMER만 결제할 수 있습니다."
            );
        }

        if (!PaymentMethod.CARD.name().equals(request.paymentMethod())) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.UNSUPPORTED_PAYMENT_METHOD,
                    "결제 수단은 CARD만 가능합니다."
            );
        }

        // 취소된 주문에 결제가 저장되지 않도록 주문 행을 잠근다
        Order order = orderRepository.findByIdForUpdate(request.orderId())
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
                    "본인의 주문만 결제할 수 있습니다."
            );
        }

        // 결제할 수 없는 상태면 409. 뒤에서 결제 저장이 실패하면 이 변경도 롤백된다
        order.pay();

        // 금액은 요청 값이 아니라 주문 총액을 쓴다. 매장 수수료율이 없으면 공통 수수료율을 적용한다
        Payment payment = new Payment(
                order,
                order.getTotalPrice(),
                order.getStore().effectiveFeeRate(feeProperties.rate()),
                PaymentMethod.CARD,
                // DB 정밀도(마이크로초)에 맞춰야 재전송 응답의 paidAt이 처음 응답과 같다
                LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS)
        );
        completePayment(currentUser, order, payment, idempotencyKey, fingerprint);
        return PaymentResponse.from(payment);
    }

    // 모의 결제와 토스 결제가 함께 쓴다. 주문 행을 잠그고 order.pay()를 부른 뒤에 호출해야 한다
    private void completePayment(User currentUser, Order order, Payment payment, String idempotencyKey,
                                 String fingerprint) {
        if (paymentRepository.existsByOrderId(order.getId())) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    ErrorCode.ORDER_ALREADY_PAID,
                    "이미 결제된 주문입니다."
            );
        }
        try {
            // 동시에 결제하면 위 검사를 둘 다 통과할 수 있어, 바로 INSERT해서 UNIQUE 위반을 409로 바꾼다
            paymentRepository.saveAndFlush(payment);
        } catch (DataIntegrityViolationException e) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    ErrorCode.ORDER_ALREADY_PAID,
                    "이미 결제된 주문입니다."
            );
        }

        // 결제와 함께 커밋되므로 Redis 기록이 사라져도 같은 키의 재시도에 처음 응답을 줄 수 있다
        if (idempotencyKey != null) {
            try {
                idempotencyKeyRepository.saveAndFlush(new PaymentIdempotencyKey(
                        currentUser, idempotencyKey, fingerprint, payment, LocalDateTime.now(clock)));
            } catch (DataIntegrityViolationException e) {
                // 같은 키로 다른 주문을 동시에 결제한 경우. Redis 기록이 만료돼 둘 다 통과했을 때만 생긴다
                throw new ApiException(
                        HttpStatus.CONFLICT,
                        ErrorCode.PAYMENT_IN_PROGRESS,
                        "같은 Idempotency-Key의 결제가 이미 처리되었습니다. 잠시 후 다시 시도해 주세요."
                );
            }
        }

        // Kafka 발행은 커밋된 뒤 따로 하므로 Kafka가 멈춰도 결제는 성공한다
        outboxEventRecorder.paymentCompleted(payment);

        log.info("결제 완료 paymentId={}, orderId={}, storeId={}, amount={}, status={}, pg={}",
                payment.getId(), order.getId(), order.getStore().getId(), payment.getAmount(), payment.getStatus(),
                payment.getPgProvider());
    }

    // 토스 결제. 승인 호출은 TossPaymentService가 트랜잭션 밖에서 하고 여기서는 앞뒤 확인과 기록만 한다

    public TossCheckoutResponse prepareTossCheckout(Long orderId, String username, String clientKey) {
        User currentUser = requireCustomer(username);
        Order order = findOwnOrder(orderId, currentUser, false);
        requirePayableWithoutPayment(order);
        return new TossCheckoutResponse(
                clientKey,
                customerKey(currentUser),
                TOSS_ORDER_ID_PREFIX + order.getId() + "-" + randomHex(),
                order.getTotalPrice(),
                orderName(order));
    }

    // 여기서 거절하면 토스 승인을 부르지 않으므로 고객에게 청구되지 않는다
    @Transactional(readOnly = true)
    public void validateTossConfirm(TossConfirmRequest request, String username) {
        User currentUser = requireCustomer(username);
        Order order = findOwnOrder(request.orderId(), currentUser, false);

        // 다른 주문의 결제를 이 주문에 붙이지 못하게 한다
        Matcher matcher = TOSS_ORDER_ID_PATTERN.matcher(request.tossOrderId());
        if (!matcher.matches() || !matcher.group(1).equals(String.valueOf(order.getId()))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.INVALID_PG_ORDER_ID,
                    "이 주문의 결제 주문번호가 아닙니다. 결제를 다시 시작해 주세요.");
        }
        // 화면에서 온 금액은 조작될 수 있다
        if (request.amount() != order.getTotalPrice()) {
            log.warn("토스 승인 금액 불일치 — 승인하지 않음 orderId={}, orderAmount={}, requestAmount={}",
                    order.getId(), order.getTotalPrice(), request.amount());
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.PAYMENT_AMOUNT_MISMATCH,
                    "결제 금액이 주문 금액과 다릅니다. 결제가 승인되지 않았습니다.");
        }
        requirePayableWithoutPayment(order);
    }

    // 새로 고침이나 재전송에 처음 결과를 돌려준다. 결제 키를 알아도 남의 결제는 볼 수 없다
    @Transactional(readOnly = true)
    public Optional<PaymentResponse> findTossPayment(String paymentKey, String username, Long orderId) {
        return paymentRepository.findWithOrderByPgPaymentKey(paymentKey)
                .map(payment -> {
                    User currentUser = requireCustomer(username);
                    if (!payment.getOrder().getUser().getId().equals(currentUser.getId())
                            || !payment.getOrder().getId().equals(orderId)) {
                        throw new ApiException(HttpStatus.FORBIDDEN, "본인의 결제만 확인할 수 있습니다.");
                    }
                    return PaymentResponse.atPayment(payment);
                });
    }

    // 여기서 예외가 나면 호출한 쪽이 토스 결제를 보상 취소한다
    @Transactional
    public PaymentResponse recordTossPayment(TossConfirmRequest request, String username, TossPayment approved,
                                             String idempotencyKey, String fingerprint) {
        User currentUser = requireCustomer(username);
        // 승인을 기다리는 동안 고객이 주문을 취소했을 수 있다
        Order order = findOwnOrder(request.orderId(), currentUser, true);
        return recordApproved(currentUser, order, approved, idempotencyKey, fingerprint);
    }

    // 고객이 떠난 뒤 확인된 승인을 복구 작업이 기록한다.
    // 본인 확인은 승인 전에 끝났고, 그 사이 역할이 바뀌었어도 낸 돈은 기록해야 하므로 역할을 다시 보지 않는다
    @Transactional
    public void recordRecoveredTossPayment(Long orderId, TossPayment approved) {
        Order order = orderRepository.findByIdForUpdate(orderId).orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, ErrorCode.ORDER_NOT_FOUND, "주문이 없습니다."));
        recordApproved(order.getUser(), order, approved, null, null);
    }

    // 주문 행을 잠근 상태에서 부른다. 잠금 순서는 항상 주문, 승인 시도 순이다
    private PaymentResponse recordApproved(User currentUser, Order order, TossPayment approved, String idempotencyKey,
                                           String fingerprint) {
        order.pay();

        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        LocalDateTime approvedAt = approved.approvedAtIn(clock.getZone());
        Payment payment = Payment.approvedByGateway(
                order,
                order.getTotalPrice(),
                order.getStore().effectiveFeeRate(feeProperties.rate()),
                PaymentMethod.CARD,
                now,
                PgProvider.TOSS,
                approved.paymentKey(),
                approved.orderId(),
                approvedAt != null ? approvedAt : now);
        // 복구 작업이 먼저 돌려주기로 했다면 예외가 나서 결제도 롤백된다
        paymentAttemptRepository.findByPaymentKeyForUpdate(approved.paymentKey()).ifPresent(attempt -> {
            if (attempt.isCompensated()) {
                throw PaymentAttemptService.alreadyCompensated();
            }
            attempt.markRecorded(now);
        });
        completePayment(currentUser, order, payment, idempotencyKey, fingerprint);
        return PaymentResponse.from(payment);
    }

    private User requireCustomer(String username) {
        User currentUser = userRepository.findByUsername(username)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "존재하지 않는 회원입니다."));
        if (currentUser.getRole() != Role.CUSTOMER) {
            throw new ApiException(HttpStatus.FORBIDDEN, "CUSTOMER만 결제할 수 있습니다.");
        }
        return currentUser;
    }

    private Order findOwnOrder(Long orderId, User currentUser, boolean forUpdate) {
        Optional<Order> found = forUpdate ? orderRepository.findByIdForUpdate(orderId) : orderRepository.findById(orderId);
        Order order = found.orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, ErrorCode.ORDER_NOT_FOUND, "주문이 없습니다."));
        if (!order.getUser().getId().equals(currentUser.getId())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "본인의 주문만 결제할 수 있습니다.");
        }
        return order;
    }

    private void requirePayableWithoutPayment(Order order) {
        order.requirePayable();
        if (paymentRepository.existsByOrderId(order.getId())) {
            throw new ApiException(HttpStatus.CONFLICT, ErrorCode.ORDER_ALREADY_PAID, "이미 결제된 주문입니다.");
        }
    }

    private static String orderName(Order order) {
        List<OrderItem> items = order.getOrderItems();
        String name = items.isEmpty() ? "주문 #" + order.getId()
                : items.get(0).getMenuName() + (items.size() > 1 ? " 외 " + (items.size() - 1) + "건" : "");
        return name.length() <= 100 ? name : name.substring(0, 100);
    }

    // 회원 아이디나 이메일을 토스로 보내지 않도록 회원 id의 해시를 쓴다
    private static String customerKey(User user) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(("delivery-mini-customer:" + user.getId()).getBytes(StandardCharsets.UTF_8));
            return "cust_" + HexFormat.of().formatHex(digest).substring(0, 40);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256을 사용할 수 없습니다.", e);
        }
    }

    private static String randomHex() {
        byte[] bytes = new byte[8];
        RANDOM.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }
}
