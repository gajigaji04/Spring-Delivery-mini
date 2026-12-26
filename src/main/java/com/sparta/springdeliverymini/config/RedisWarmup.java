package com.sparta.springdeliverymini.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

// 기동할 때 Redis 연결을 미리 맺는다. Lettuce는 첫 명령 때 연결하므로, 무료 배포에서 서버가 깨어난 뒤 첫 결제가 시간 초과로 503이 났다.
// 실패해도 기동은 계속하고 결제할 때 다시 연결한다
@Slf4j
@Component
@Profile("prod")
@RequiredArgsConstructor
public class RedisWarmup {

    private final StringRedisTemplate redisTemplate;

    // 기동 후 정산 집계(scheduler.SettlementStartupCatchUp)가 Redis 락을 쓰므로 먼저 연결한다
    @EventListener(ApplicationReadyEvent.class)
    @Order(0)
    public void warmUp() {
        long started = System.nanoTime();
        try {
            redisTemplate.hasKey("warmup"); // 값을 쓰지 않고 연결만 맺는다
            log.info("Redis 연결 예열 완료 ({}ms)", (System.nanoTime() - started) / 1_000_000);
        } catch (DataAccessException e) {
            log.warn("Redis 연결 예열 실패 — 기동은 계속하고 요청 때 다시 연결 ({}ms): {}",
                    (System.nanoTime() - started) / 1_000_000, e.getMessage());
        }
    }
}
