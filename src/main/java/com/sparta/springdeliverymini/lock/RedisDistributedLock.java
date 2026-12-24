package com.sparta.springdeliverymini.lock;

import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

// Redis 한 대를 쓰는 분산 락. SET NX PX로 잡고, 값이 내 token일 때만 지운다.
// 확인과 삭제를 따로 보내면 그 사이 락이 만료돼 다른 서버의 락을 지울 수 있어 Lua로 한 번에 처리한다.
// 실행 중에 TTL을 늘리지는 않는다. 넘기면 경고만 남기고, 중복 정산은 DB UNIQUE가 막는다.
@Slf4j
@Component
public class RedisDistributedLock implements DistributedLock {

    static final String KEY_PREFIX = "lock:";

    // ARGV[1]은 token, ARGV[2]는 남은 최소 유지 시간(ms)
    private static final RedisScript<Long> RELEASE_SCRIPT = RedisScript.of("""
            if redis.call('GET', KEYS[1]) ~= ARGV[1] then
                return 0
            end
            local holdMillis = tonumber(ARGV[2])
            if holdMillis > 0 then
                return redis.call('PEXPIRE', KEYS[1], holdMillis)
            end
            return redis.call('DEL', KEYS[1])
            """, Long.class);

    private final StringRedisTemplate redisTemplate;
    private final MeterRegistry meterRegistry;

    public RedisDistributedLock(StringRedisTemplate redisTemplate, MeterRegistry meterRegistry) {
        this.redisTemplate = redisTemplate;
        this.meterRegistry = meterRegistry;
        // 0으로 먼저 등록해야 알림 규칙의 increase()가 첫 번째부터 잡는다
        meterRegistry.counter("redis.failures", "operation", "lock.acquire");
        meterRegistry.counter("redis.failures", "operation", "lock.release");
    }

    @Override
    public boolean executeIfAcquired(String name, Duration lockAtMostFor, Duration lockAtLeastFor, Runnable task) {
        if (lockAtMostFor.isNegative() || lockAtMostFor.isZero()) {
            throw new IllegalArgumentException("lockAtMostFor는 0보다 커야 합니다: " + lockAtMostFor);
        }
        if (lockAtLeastFor.isNegative() || lockAtLeastFor.compareTo(lockAtMostFor) > 0) {
            throw new IllegalArgumentException(
                    "lockAtLeastFor는 0 이상, lockAtMostFor 이하여야 합니다: " + lockAtLeastFor + " / " + lockAtMostFor);
        }

        String key = KEY_PREFIX + name;
        // 해제할 때 내 락인지 구분한다
        String token = UUID.randomUUID().toString();

        Boolean acquired;
        try {
            acquired = redisTemplate.opsForValue().setIfAbsent(key, token, lockAtMostFor);
        } catch (DataAccessException e) {
            // 시간 초과라면 락이 남았을 수도 있지만 lockAtMostFor 뒤에 풀린다
            meterRegistry.counter("redis.failures", "operation", "lock.acquire").increment();
            throw new LockUnavailableException("분산 락 상태를 확인할 수 없습니다: " + name, e);
        }
        if (!Boolean.TRUE.equals(acquired)) {
            return false;
        }

        // 시스템 시계가 바뀌어도 영향받지 않도록 nanoTime으로 잰다
        long startedAt = System.nanoTime();
        try {
            task.run();
        } finally {
            long elapsedMillis = Duration.ofNanos(System.nanoTime() - startedAt).toMillis();
            if (elapsedMillis > lockAtMostFor.toMillis()) {
                meterRegistry.counter(OVERRUN_METRIC, "lock", name).increment();
                log.warn("락 유지 시간보다 오래 실행됨 — 실행 중 락이 풀려 다른 인스턴스가 실행했을 수 있음 lock={}, elapsedMs={}, lockAtMostFor={}",
                        name, elapsedMillis, lockAtMostFor);
            }
            release(key, name, token, Math.max(lockAtLeastFor.toMillis() - elapsedMillis, 0));
        }
        return true;
    }

    // 해제에 실패해도 작업 결과는 바꾸지 않는다. 락은 TTL이 지나면 풀린다
    private void release(String key, String name, String token, long holdMillis) {
        try {
            redisTemplate.execute(RELEASE_SCRIPT, List.of(key), token, String.valueOf(holdMillis));
        } catch (DataAccessException e) {
            meterRegistry.counter("redis.failures", "operation", "lock.release").increment();
            log.warn("분산 락 해제 실패 — TTL 만료로 풀림 lock={}", name, e);
        }
    }
}
