package com.sparta.springdeliverymini.event;

import com.sparta.springdeliverymini.config.OutboxProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.SmartLifecycle;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.stereotype.Component;

import java.util.concurrent.ScheduledFuture;

// Outbox를 주기적으로 발행한다.
// @Scheduled를 쓰면 정산 스케줄러를 끈 서버에서 발행까지 멈추므로 전용 스레드를 쓴다.
// 예외가 나도 다음 주기에 다시 시도하고, 종료할 때 못 끝낸 이벤트는 PENDING으로 남는다.
@Slf4j
@Component
@ConditionalOnProperty(name = "outbox.publisher.enabled", havingValue = "true", matchIfMissing = true)
public class OutboxPublishScheduler implements SmartLifecycle {

    private final OutboxPublisher outboxPublisher;
    private final OutboxProperties properties;
    private final ThreadPoolTaskScheduler taskScheduler;
    private volatile ScheduledFuture<?> scheduled;

    public OutboxPublishScheduler(OutboxPublisher outboxPublisher, OutboxProperties properties) {
        this.outboxPublisher = outboxPublisher;
        this.properties = properties;
        this.taskScheduler = new ThreadPoolTaskScheduler();
        this.taskScheduler.setPoolSize(1); // 한 서버에서는 batch를 하나씩만 발행한다
        this.taskScheduler.setThreadNamePrefix("outbox-publisher-");
        this.taskScheduler.setWaitForTasksToCompleteOnShutdown(true);
        this.taskScheduler.setAwaitTerminationSeconds(10);
    }

    @Override
    public void start() {
        taskScheduler.initialize();
        scheduled = taskScheduler.scheduleWithFixedDelay(this::publish, properties.publisher().fixedDelay());
        log.info("Outbox 발행 시작 topic={}, fixedDelay={}", properties.topic(), properties.publisher().fixedDelay());
    }

    @Override
    public void stop() {
        ScheduledFuture<?> current = scheduled;
        if (current != null) {
            current.cancel(false);
        }
        taskScheduler.shutdown();
        scheduled = null;
    }

    @Override
    public boolean isRunning() {
        return scheduled != null;
    }

    private void publish() {
        try {
            outboxPublisher.publishPending();
        } catch (RuntimeException e) {
            log.error("Outbox 발행 실행 실패 — 다음 주기에 다시 시도", e);
        }
    }
}
