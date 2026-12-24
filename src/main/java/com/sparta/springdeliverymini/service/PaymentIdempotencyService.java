package com.sparta.springdeliverymini.service;

import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import com.sparta.springdeliverymini.config.PaymentIdempotencyProperties;
import com.sparta.springdeliverymini.dto.PaymentRequest;
import com.sparta.springdeliverymini.dto.PaymentResponse;
import com.sparta.springdeliverymini.dto.TossConfirmRequest;
import com.sparta.springdeliverymini.exception.ApiException;
import com.sparta.springdeliverymini.exception.ErrorCode;
import com.sparta.springdeliverymini.service.PaymentService.IdempotentPayment;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

// 같은 Idempotency-Key로 다시 온 결제 요청에 처음 응답을 돌려준다. 다른 요청이면 422, 처리 중이면 409.
// 중복 결제 자체는 DB 제약이 막으므로 Redis 기록이 사라져도 두 번 결제되지는 않는다.
//
// - 커밋되기 전에 완료로 기록하지 않도록 이 클래스에는 @Transactional을 두지 않는다.
// - Redis에 완료 응답이 없으면 결제와 함께 저장한 payment_idempotency_keys에서 찾는다.
// - Redis 장애로 처리 중 기록을 남길 수 없으면 새 결제를 하지 않고 503을 준다. 동시에 온 같은 요청을 거를 수 없기 때문이다.
@Slf4j
@Service
public class PaymentIdempotencyService {

    static final String KEY_PREFIX = "idempotency:payment:";

    // 클라이언트가 만든 임의 문자열이라 길이와 문자를 제한한다
    private static final Pattern KEY_PATTERN = Pattern.compile("[A-Za-z0-9_-]{1,64}");

    // 내가 남긴 처리 중 기록일 때만 완료로 바꾼다. 만료된 뒤 다른 요청이 잡은 키를 덮어쓰지 않기 위해서다
    private static final RedisScript<Long> COMPLETE_SCRIPT = RedisScript.of("""
            if redis.call('GET', KEYS[1]) ~= ARGV[1] then
                return 0
            end
            redis.call('SET', KEYS[1], ARGV[2], 'PX', ARGV[3])
            return 1
            """, Long.class);

    // 내가 남긴 기록일 때만 지운다
    private static final RedisScript<Long> RELEASE_SCRIPT = RedisScript.of("""
            if redis.call('GET', KEYS[1]) ~= ARGV[1] then
                return 0
            end
            return redis.call('DEL', KEYS[1])
            """, Long.class);

    private final PaymentService paymentService;
    private final TossPaymentService tossPaymentService;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final PaymentIdempotencyProperties properties;
    private final MeterRegistry meterRegistry;

    public PaymentIdempotencyService(PaymentService paymentService,
                                     TossPaymentService tossPaymentService,
                                     StringRedisTemplate redisTemplate,
                                     ObjectMapper objectMapper,
                                     PaymentIdempotencyProperties properties,
                                     MeterRegistry meterRegistry) {
        this.paymentService = paymentService;
        this.tossPaymentService = tossPaymentService;
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
        this.properties = properties;
        this.meterRegistry = meterRegistry;
        // 0으로 먼저 등록해야 알림 규칙의 increase()가 첫 실패부터 잡는다
        for (String operation : List.of("idempotency.acquire", "idempotency.read",
                "idempotency.complete", "idempotency.release")) {
            meterRegistry.counter("redis.failures", "operation", operation);
        }
    }

    public record PaymentResult(PaymentResponse response, boolean replayed) {
    }

    // token은 내가 남긴 기록인지, fingerprint는 같은 요청인지 확인하는 값
    record IdempotencyRecord(State state, String fingerprint, String token, PaymentResponse response) {
        enum State { PROCESSING, COMPLETED }

        static IdempotencyRecord processing(String fingerprint) {
            return new IdempotencyRecord(State.PROCESSING, fingerprint, UUID.randomUUID().toString(), null);
        }

        static IdempotencyRecord completed(String fingerprint, PaymentResponse response) {
            return new IdempotencyRecord(State.COMPLETED, fingerprint, null, response);
        }
    }

    @FunctionalInterface
    public interface IdempotentPaymentAction {
        PaymentResult execute(String idempotencyKey, String fingerprint);
    }

    public PaymentResult pay(PaymentRequest request, String username, String idempotencyKey) {
        // 헤더가 없으면 Redis를 쓰지 않는다
        if (idempotencyKey == null) {
            return new PaymentResult(paymentService.pay(request, username), false);
        }
        return execute(username, idempotencyKey, fingerprint(request),
                (key, fingerprint) -> new PaymentResult(paymentService.pay(request, username, key, fingerprint), false));
    }

    // 헤더가 없어도 결제 키 UNIQUE와 토스 멱등 키가 중복 승인을 막는다
    public PaymentResult confirmToss(TossConfirmRequest request, String username, String idempotencyKey) {
        if (idempotencyKey == null) {
            return tossPaymentService.confirm(request, username, null, null);
        }
        return execute(username, idempotencyKey, fingerprint(request),
                (key, fingerprint) -> tossPaymentService.confirm(request, username, key, fingerprint));
    }

    private PaymentResult execute(String username, String idempotencyKey, String fingerprint,
                                  IdempotentPaymentAction action) {
        if (!KEY_PATTERN.matcher(idempotencyKey).matches()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.INVALID_IDEMPOTENCY_KEY,
                    "Idempotency-Key는 영문·숫자·'-'·'_'로 1~64자여야 합니다.");
        }

        String key = redisKey(username, idempotencyKey);
        String processing = objectMapper.writeValueAsString(IdempotencyRecord.processing(fingerprint));

        boolean acquired;
        try {
            acquired = acquire(key, processing);
        } catch (DataAccessException e) {
            // 타임아웃이면 기록이 남았는지 알 수 없다. 이미 커밋된 결제면 DB에서 응답을 찾고, 아니면 503
            redisFailure("idempotency.acquire");
            return replayFromDb(username, idempotencyKey, fingerprint).orElseThrow(() -> unavailable(e));
        }
        if (!acquired) {
            return new PaymentResult(storedResponse(key, username, idempotencyKey, fingerprint), true);
        }

        // 완료 기록이 만료된 뒤의 재시도일 수 있어 DB를 먼저 확인한다
        PaymentResponse response;
        boolean replayed;
        try {
            Optional<IdempotentPayment> committed = paymentService.findIdempotentPayment(username, idempotencyKey);
            if (committed.isPresent()) {
                requireSameRequest(committed.get().fingerprint(), fingerprint);
                response = committed.get().response();
                replayed = true;
            } else {
                PaymentResult result = action.execute(idempotencyKey, fingerprint);
                response = result.response();
                replayed = result.replayed();
            }
        } catch (RuntimeException e) {
            // 실패한 결제는 같은 키로 다시 시도할 수 있게 한다
            release(key, processing);
            throw e;
        }

        // 다음 재시도는 DB까지 가지 않도록 Redis를 다시 채운다
        complete(key, processing, IdempotencyRecord.completed(fingerprint, response));
        return new PaymentResult(response, replayed);
    }

    // 같은 키로 동시에 온 요청 중 하나만 통과한다
    private boolean acquire(String key, String processing) {
        return Boolean.TRUE.equals(
                redisTemplate.opsForValue().setIfAbsent(key, processing, properties.processingTtl()));
    }

    // 결제 커밋 직후 Redis가 내려가 처리 중 기록만 남은 경우에도 DB에서 처음 응답을 찾는다
    private PaymentResponse storedResponse(String key, String username, String idempotencyKey, String fingerprint) {
        String stored;
        try {
            stored = redisTemplate.opsForValue().get(key);
        } catch (DataAccessException e) {
            redisFailure("idempotency.read");
            return replayFromDb(username, idempotencyKey, fingerprint).orElseThrow(() -> unavailable(e)).response();
        }
        if (stored != null) {
            IdempotencyRecord record = objectMapper.readValue(stored, IdempotencyRecord.class);
            requireSameRequest(record.fingerprint(), fingerprint);
            if (record.state() == IdempotencyRecord.State.COMPLETED) {
                return record.response();
            }
        }
        // 여기서 처리 중 기록을 다시 잡지 않는다. 이 경로에서는 결제를 실행하지 않는다
        return replayFromDb(username, idempotencyKey, fingerprint).orElseThrow(PaymentIdempotencyService::inProgress)
                .response();
    }

    private Optional<PaymentResult> replayFromDb(String username, String idempotencyKey, String fingerprint) {
        return paymentService.findIdempotentPayment(username, idempotencyKey)
                .map(committed -> {
                    requireSameRequest(committed.fingerprint(), fingerprint);
                    return new PaymentResult(committed.response(), true);
                });
    }

    private static void requireSameRequest(String storedFingerprint, String fingerprint) {
        if (!storedFingerprint.equals(fingerprint)) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, ErrorCode.IDEMPOTENCY_KEY_REUSED,
                    "같은 Idempotency-Key로 다른 결제 요청을 보낼 수 없습니다.");
        }
    }

    // 결제는 이미 끝났으므로 기록에 실패해도 응답은 그대로 준다
    private void complete(String key, String processing, IdempotencyRecord completed) {
        Long orderId = completed.response().orderId();
        try {
            Long updated = redisTemplate.execute(COMPLETE_SCRIPT, List.of(key),
                    processing, objectMapper.writeValueAsString(completed),
                    String.valueOf(properties.completedTtl().toMillis()));
            if (!Long.valueOf(1).equals(updated)) {
                // 이후 재시도는 DB 기록으로 응답한다
                log.warn("결제 멱등성 완료 기록 생략 — 처리 중 기록이 이미 만료됨 orderId={}", orderId);
            }
        } catch (DataAccessException e) {
            redisFailure("idempotency.complete");
            log.warn("결제 멱등성 완료 기록 실패 — 결제는 완료됨, 처리 중 기록은 TTL 뒤 만료 orderId={}", orderId, e);
        }
    }

    private void release(String key, String processing) {
        try {
            redisTemplate.execute(RELEASE_SCRIPT, List.of(key), processing);
        } catch (DataAccessException e) {
            redisFailure("idempotency.release");
            log.warn("결제 멱등성 처리 중 기록 삭제 실패 — TTL 뒤 만료", e);
        }
    }

    // 사용자별로 키를 나누고, 아이디가 Redis에 그대로 남지 않도록 해시한다
    static String redisKey(String username, String idempotencyKey) {
        return KEY_PREFIX + sha256(username + "\n" + idempotencyKey);
    }

    // 금액은 요청으로 받지 않으므로 넣지 않는다
    static String fingerprint(PaymentRequest request) {
        return sha256(request.orderId() + "\n" + request.paymentMethod());
    }

    static String fingerprint(TossConfirmRequest request) {
        return sha256("toss\n" + request.orderId() + "\n" + request.paymentKey() + "\n"
                + request.tossOrderId() + "\n" + request.amount());
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256을 사용할 수 없습니다.", e);
        }
    }

    private void redisFailure(String operation) {
        meterRegistry.counter("redis.failures", "operation", operation).increment();
    }

    private static ApiException unavailable(DataAccessException e) {
        log.warn("결제 멱등성 저장소(Redis) 사용 불가 — 결제하지 않고 503", e);
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, ErrorCode.PAYMENT_UNAVAILABLE,
                "일시적으로 결제를 처리할 수 없습니다. 잠시 후 같은 Idempotency-Key로 다시 시도해 주세요.");
    }

    private static ApiException inProgress() {
        return new ApiException(HttpStatus.CONFLICT, ErrorCode.PAYMENT_IN_PROGRESS,
                "같은 Idempotency-Key의 결제가 처리 중입니다. 잠시 후 다시 시도해 주세요.");
    }
}
