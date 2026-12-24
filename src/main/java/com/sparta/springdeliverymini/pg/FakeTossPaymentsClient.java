package com.sparta.springdeliverymini.pg;

import com.sparta.springdeliverymini.config.TossPaymentsProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

// 토스에 접속하지 않고 결제창 인증, 승인, 조회, 취소를 메모리에서 흉내 낸다.
// 키나 인터넷 없이 시연하고, 응답 유실처럼 실제 토스에서 만들기 어려운 장애를 재현하려고 만들었다.
// 서버를 재시작하면 기록이 사라지고 서버 1대에서만 쓸 수 있다.
@Slf4j
@Component
@ConditionalOnProperty(name = "toss.payments.mode", havingValue = "fake")
public class FakeTossPaymentsClient implements TossPaymentsClient {

    public static final String PAYMENT_KEY_PREFIX = "fake_";

    public enum Scenario {
        SUCCESS,
        CARD_REJECTED, // 카드사 거절
        RESPONSE_LOST, // 승인은 됐는데 응답이 유실됨
        PG_DELAYED // 첫 요청은 처리되지 않고 시간 초과, 다시 보내면 승인
    }

    private static final Duration AUTHORIZATION_TTL = Duration.ofMinutes(30);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final Clock clock;
    private final Map<String, FakePayment> payments = new ConcurrentHashMap<>();
    private final Map<String, Object> confirmResults = new ConcurrentHashMap<>(); // 값은 TossPayment 또는 TossApiException

    private final List<TossTransaction> transactions = new CopyOnWriteArrayList<>(); // 일어난 순서대로

    public FakeTossPaymentsClient(Clock clock) {
        this.clock = clock;
        log.warn("토스페이먼츠 결제: 가짜 PG 모드 — 토스 서버에 접속하지 않음 (데모·테스트 전용)");
    }

    private static final class FakePayment {
        final String paymentKey;
        final String orderId;
        final long totalAmount;
        final Scenario scenario;
        final Instant authorizedAt;
        long balanceAmount;
        String status = "IN_PROGRESS";
        String approvedAt;
        boolean delayedOnce;

        FakePayment(String paymentKey, String orderId, long totalAmount, Scenario scenario, Instant authorizedAt) {
            this.paymentKey = paymentKey;
            this.orderId = orderId;
            this.totalAmount = totalAmount;
            this.balanceAmount = totalAmount;
            this.scenario = scenario;
            this.authorizedAt = authorizedAt;
        }

        TossPayment snapshot() {
            return new TossPayment(paymentKey, orderId, status, totalAmount, balanceAmount, "카드", approvedAt);
        }
    }

    // 실제로는 토스 결제창이 하는 일
    public String authorize(String orderId, long amount, Scenario scenario) {
        if (orderId == null || orderId.length() < 6 || orderId.length() > 64 || amount <= 0) {
            throw new IllegalArgumentException("주문번호(6~64자)와 양수 금액이 필요합니다.");
        }
        byte[] bytes = new byte[12];
        RANDOM.nextBytes(bytes);
        String paymentKey = PAYMENT_KEY_PREFIX + HexFormat.of().formatHex(bytes);
        payments.put(paymentKey, new FakePayment(paymentKey, orderId, amount,
                scenario == null ? Scenario.SUCCESS : scenario, clock.instant()));
        return paymentKey;
    }

    @Override
    public boolean enabled() {
        return true;
    }

    @Override
    public String clientKey() {
        return "fake_ck";
    }

    @Override
    public TossPaymentsProperties.Mode mode() {
        return TossPaymentsProperties.Mode.FAKE;
    }

    @Override
    public TossPayment confirm(String paymentKey, String orderId, long amount, String idempotencyKey) {
        if (idempotencyKey != null) {
            Object previous = confirmResults.get(idempotencyKey);
            if (previous instanceof TossPayment payment) {
                return payment;
            }
            if (previous instanceof TossApiException error) {
                throw error;
            }
        }
        FakePayment payment = payments.get(paymentKey);
        if (payment == null) {
            throw new TossApiException(404, "NOT_FOUND_PAYMENT_SESSION", "결제 시간이 만료되어 결제 진행 데이터가 존재하지 않습니다.");
        }
        synchronized (payment) {
            expireIfStale(payment);
            if ("EXPIRED".equals(payment.status)) {
                throw new TossApiException(404, "NOT_FOUND_PAYMENT_SESSION", "결제 시간이 만료되어 결제 진행 데이터가 존재하지 않습니다.");
            }
            if (!payment.orderId.equals(orderId) || payment.totalAmount != amount) {
                throw new TossApiException(400, "INVALID_REQUEST", "결제창에서 인증한 주문번호·금액과 다릅니다.");
            }
            if ("DONE".equals(payment.status) || payment.status.contains("CANCELED")) {
                throw new TossApiException(400, TossApiException.ALREADY_PROCESSED_PAYMENT, "이미 처리된 결제 입니다.");
            }
            switch (payment.scenario) {
                case CARD_REJECTED -> {
                    payment.status = "ABORTED";
                    TossApiException error = new TossApiException(403, "REJECT_CARD_COMPANY", "결제 승인이 거절되었습니다.");
                    remember(idempotencyKey, error);
                    throw error;
                }
                case PG_DELAYED -> {
                    if (!payment.delayedOnce) {
                        payment.delayedOnce = true; // 이번 요청은 처리하지 않는다
                        throw new TossUnknownResultException("가짜 PG 응답 시간 초과 operation=confirm (처리 안 됨)");
                    }
                }
                default -> {
                }
            }
            approve(payment);
            TossPayment result = payment.snapshot();
            remember(idempotencyKey, result);
            if (payment.scenario == Scenario.RESPONSE_LOST) {
                // 승인은 끝났지만 응답이 오지 않은 상황
                throw new TossUnknownResultException("가짜 PG 응답 시간 초과 operation=confirm (승인은 됨)");
            }
            return result;
        }
    }

    @Override
    public TossPayment getPayment(String paymentKey) {
        FakePayment payment = payments.get(paymentKey);
        if (payment == null) {
            throw new TossApiException(404, "NOT_FOUND_PAYMENT", "존재하지 않는 결제 정보 입니다.");
        }
        synchronized (payment) {
            expireIfStale(payment);
            return payment.snapshot();
        }
    }

    @Override
    public TossPayment cancel(String paymentKey, String cancelReason, Long cancelAmount, String idempotencyKey) {
        FakePayment payment = payments.get(paymentKey);
        if (payment == null) {
            throw new TossApiException(404, "NOT_FOUND_PAYMENT", "존재하지 않는 결제 정보 입니다.");
        }
        synchronized (payment) {
            if ("CANCELED".equals(payment.status)) {
                throw new TossApiException(400, TossApiException.ALREADY_CANCELED_PAYMENT, "이미 취소된 결제 입니다.");
            }
            if (!"DONE".equals(payment.status) && !"PARTIAL_CANCELED".equals(payment.status)) {
                throw new TossApiException(403, "NOT_CANCELABLE_PAYMENT", "취소 할 수 없는 결제 입니다.");
            }
            long amount = cancelAmount == null ? payment.balanceAmount : cancelAmount;
            if (amount <= 0 || amount > payment.balanceAmount) {
                throw new TossApiException(403, "NOT_CANCELABLE_AMOUNT", "취소 할 수 없는 금액 입니다.");
            }
            payment.balanceAmount -= amount;
            payment.status = payment.balanceAmount == 0 ? "CANCELED" : "PARTIAL_CANCELED";
            addTransaction(payment, amount);
            log.info("가짜 PG 취소 amount={}, balance={}", amount, payment.balanceAmount);
            return payment.snapshot();
        }
    }

    private void expireIfStale(FakePayment payment) {
        if ("IN_PROGRESS".equals(payment.status)
                && clock.instant().isAfter(payment.authorizedAt.plus(AUTHORIZATION_TTL))) {
            payment.status = "EXPIRED";
        }
    }

    private void approve(FakePayment payment) {
        payment.status = "DONE";
        payment.approvedAt = OffsetDateTime.now(clock).toString();
        addTransaction(payment, payment.totalAmount);
    }

    private void addTransaction(FakePayment payment, long amount) {
        transactions.add(new TossTransaction("fake_tx_" + (transactions.size() + 1) + "_" + payment.paymentKey,
                payment.paymentKey, payment.orderId, payment.status, OffsetDateTime.now(clock).toString(), amount));
    }

    @Override
    public List<TossTransaction> getTransactions(LocalDateTime start, LocalDateTime end, String startingAfter,
                                                 int limit, Duration timeout) {
        return transactions.stream()
                .dropWhile(t -> startingAfter != null && !t.transactionKey().equals(startingAfter))
                .skip(startingAfter == null ? 0 : 1)
                .filter(t -> !t.transactionAtIn(clock.getZone()).isBefore(start)
                        && t.transactionAtIn(clock.getZone()).isBefore(end))
                .limit(limit)
                .toList();
    }

    private void remember(String idempotencyKey, Object result) {
        if (idempotencyKey != null) {
            confirmResults.put(idempotencyKey, result);
        }
    }
}
