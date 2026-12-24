package com.sparta.springdeliverymini.event;

import com.sparta.springdeliverymini.entity.OutboxEventStatus;
import com.sparta.springdeliverymini.repository.OutboxEventRepository;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;

// Outbox 상태 메트릭. 건수만으로는 발행이 밀린 것과 멈춘 것을 구분할 수 없어 가장 오래 기다린 시간도 함께 본다.
// 수집할 때마다 DB에서 세므로 어느 서버에서든 같은 값이고 재시작해도 이어진다.
// PENDING과 FAILED는 부분 인덱스로 세어 발행이 끝난 행이 쌓여도 느려지지 않는다.
@Component
public class OutboxMetrics {

    public OutboxMetrics(OutboxEventRepository outboxEventRepository, Clock clock, MeterRegistry meterRegistry) {
        Gauge.builder("outbox.events", outboxEventRepository, r -> r.countByStatus(OutboxEventStatus.PENDING))
                .tag("status", "pending")
                .description("발행 대기 중인 Outbox 이벤트 수")
                .register(meterRegistry);
        Gauge.builder("outbox.events", outboxEventRepository, r -> r.countByStatus(OutboxEventStatus.FAILED))
                .tag("status", "failed")
                .description("재시도 한도를 넘겨 자동 발행이 중단된 Outbox 이벤트 수 (관리자 재발행 대상)")
                .register(meterRegistry);
        Gauge.builder("outbox.oldest.pending.age.seconds", outboxEventRepository, r -> {
                    LocalDateTime oldest = r.findOldestCreatedAt(OutboxEventStatus.PENDING);
                    return oldest == null
                            ? 0 : Math.max(0, Duration.between(oldest, LocalDateTime.now(clock)).toSeconds());
                })
                .description("가장 오래된 발행 대기 이벤트의 대기 시간")
                .register(meterRegistry);
    }
}
