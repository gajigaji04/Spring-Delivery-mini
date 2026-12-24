package com.sparta.springdeliverymini.event;

import com.sparta.springdeliverymini.config.OutboxProperties;
import com.sparta.springdeliverymini.entity.OutboxEvent;
import com.sparta.springdeliverymini.repository.OutboxEventRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

// 저장된 이벤트를 업무 트랜잭션과 따로 발행한다. 실제 전달은 OutboxSender가 한다.
//
// - SKIP LOCKED로 행을 잡아 서버가 여러 대여도 한 이벤트는 한 서버만 발행한다.
// - Kafka에 저장된 뒤 결과를 기록하지 못하면 같은 이벤트가 다시 간다. Consumer가 eventId로 거른다.
// - 재시도 한도를 넘으면 FAILED로 남긴다. Kafka에 보낼 수 없는 상황이라 DLT 대신 DB에 둔다.
@Slf4j
@Component
@RequiredArgsConstructor
public class OutboxPublisher {

    // 본문을 열지 않고도 어떤 이벤트인지 알 수 있게 한다
    public static final String HEADER_EVENT_ID = "eventId";
    public static final String HEADER_EVENT_TYPE = "eventType";

    private final OutboxEventRepository outboxEventRepository;
    private final OutboxSender outboxSender;
    private final OutboxProperties properties;
    private final Clock clock;

    @Transactional
    public PublishResult publishPending() {
        OutboxProperties.Publisher publisher = properties.publisher();
        List<OutboxEvent> events = outboxEventRepository.findPublishableForUpdate(
                LocalDateTime.now(clock), publisher.batchSize());
        if (events.isEmpty()) {
            return new PublishResult(0, 0, 0);
        }

        // 모두 보낸 뒤에 결과를 기다린다. 건마다 기다리면 왕복 시간이 건수만큼 쌓인다.
        // Kafka에 접속할 수 없으면 send마다 max.block.ms씩 막히므로, 바로 실패하면 나머지는 다음 주기로 미룬다.
        // 미룬 이벤트는 시도 횟수를 늘리지 않는다.
        List<CompletableFuture<?>> futures = new ArrayList<>(events.size());
        for (OutboxEvent event : events) {
            CompletableFuture<?> future = outboxSender.send(event);
            futures.add(future);
            if (future.isCompletedExceptionally()) {
                break;
            }
        }

        // 행을 잠근 채 기다리므로 시간 제한은 건마다가 아니라 batch 전체에 한 번 건다
        long deadline = System.nanoTime() + publisher.sendTimeout().toNanos();
        int published = 0;
        int retry = 0;
        int failed = 0;
        for (int i = 0; i < futures.size(); i++) {
            OutboxEvent event = events.get(i);
            try {
                futures.get(i).get(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
                event.markPublished(LocalDateTime.now(clock));
                published++;
            } catch (InterruptedException e) {
                // 종료 중이면 남은 결과를 기록하지 않는다. PENDING으로 남아 다음에 다시 발행한다
                Thread.currentThread().interrupt();
                break;
            } catch (ExecutionException | TimeoutException | RuntimeException e) {
                Throwable cause = e instanceof ExecutionException && e.getCause() != null ? e.getCause() : e;
                int failureCount = event.getAttemptCount() + 1;
                event.recordFailure(summary(cause), LocalDateTime.now(clock),
                        publisher.maxAttempts(), publisher.backoff(failureCount));
                if (event.isPending()) {
                    retry++;
                    log.warn("Outbox 발행 실패 — 재시도 예정 eventId={}, type={}, attempt={}, nextAttemptAt={}, error={}",
                            event.getEventId(), event.getEventType(), event.getAttemptCount(),
                            event.getNextAttemptAt(), event.getLastError());
                } else {
                    failed++;
                    log.error("Outbox 발행 재시도 한도 초과 — FAILED eventId={}, type={}, attempt={}, error={}",
                            event.getEventId(), event.getEventType(), event.getAttemptCount(), event.getLastError());
                }
            }
        }
        if (published > 0) {
            log.debug("Outbox 발행 published={}, retry={}, failed={}", published, retry, failed);
        }
        return new PublishResult(published, retry, failed);
    }

    private static String summary(Throwable e) {
        String message = e.getMessage();
        return message == null ? e.getClass().getName() : e.getClass().getName() + ": " + message;
    }

    // retry는 다시 시도할 건수, failed는 한도를 넘겨 끝낸 건수
    public record PublishResult(int published, int retry, int failed) {
    }
}
