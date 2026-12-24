package com.sparta.springdeliverymini.event;

import com.sparta.springdeliverymini.config.OwnerStreamProperties;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.SmartLifecycle;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

// 사장님 실시간 주문 알림(SSE)의 연결을 보관하고 알림을 보낸다.
//
// - 연결이 이 서버 메모리에만 있어 서버가 여러 대면 다른 서버의 사장님에게는 전달되지 않는다.
// - 롤백된 알림이 먼저 뜨지 않도록 커밋된 뒤에 보낸다.
// - 느린 클라이언트가 Kafka 소비를 막지 않도록 전용 스레드에서 보내고, 대기열이 차면 버린다. 알림은 DB에 있어 화면이 다시 조회한다.
@Slf4j
@Component
public class OwnerOrderStreamRegistry implements SmartLifecycle {

    public static final String CONNECTIONS_METRIC = "owner.stream.connections";
    public static final String DROPPED_METRIC = "owner.stream.events.dropped";

    private final OwnerStreamProperties properties;
    private final Map<Long, List<Connection>> connectionsByUser = new ConcurrentHashMap<>();
    private final AtomicInteger connectionCount = new AtomicInteger();
    private final ThreadPoolExecutor sender;
    private final Counter droppedCounter;
    private volatile boolean running;

    public OwnerOrderStreamRegistry(OwnerStreamProperties properties, MeterRegistry meterRegistry) {
        this.properties = properties;
        this.sender = new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(properties.sendQueueCapacity()),
                r -> {
                    Thread t = new Thread(r, "owner-stream-sender");
                    t.setDaemon(true);
                    return t;
                },
                (r, executor) -> onDropped());
        Gauge.builder(CONNECTIONS_METRIC, connectionCount, AtomicInteger::get)
                .description("열려 있는 사장님 실시간 주문 알림(SSE) 연결 수 (이 인스턴스)")
                .register(meterRegistry);
        this.droppedCounter = Counter.builder(DROPPED_METRIC)
                .description("전송 대기열이 가득 차 보내지 못한 실시간 주문 알림 수")
                .register(meterRegistry);
    }

    // storeId가 null이면 그 사장님의 모든 매장. 연결 수가 상한을 넘으면 가장 오래된 것을 닫는다
    public SseEmitter register(Long userId, Long storeId, SseEmitter emitter) {
        Connection connection = new Connection(userId, storeId, emitter);
        emitter.onCompletion(() -> remove(connection));
        emitter.onTimeout(() -> {
            // 정상 종료로 끝내야 클라이언트가 새 토큰으로 다시 연결한다
            remove(connection);
            emitter.complete();
        });
        emitter.onError(e -> remove(connection));

        List<Connection> evicted = new ArrayList<>();
        connectionsByUser.compute(userId, (id, list) -> {
            List<Connection> current = list == null ? new CopyOnWriteArrayList<>() : list;
            current.add(connection);
            while (current.size() > properties.maxConnectionsPerUser()) {
                evicted.add(current.removeFirst());
            }
            return current;
        });
        connectionCount.addAndGet(1 - evicted.size());
        evicted.forEach(c -> c.emitter().complete());

        // 첫 데이터가 나가기 전까지는 클라이언트가 연결됐는지 알 수 없다
        send(connection, SseEmitter.event().name("connected").data("ok"));
        return emitter;
    }

    @TransactionalEventListener
    public void onOwnerOrderNotified(OwnerOrderNotified event) {
        sender.execute(() -> deliver(event));
    }

    // 클라이언트가 말없이 사라지면 써 보기 전까지 알 수 없다
    public void sendHeartbeat() {
        for (List<Connection> list : connectionsByUser.values()) {
            for (Connection connection : list) {
                send(connection, SseEmitter.event().comment("ping"));
            }
        }
    }

    public int connectionCount() {
        return connectionCount.get();
    }

    void deliver(OwnerOrderNotified event) {
        List<Connection> list = connectionsByUser.get(event.ownerId());
        if (list == null) {
            return;
        }
        for (Connection connection : list) {
            if (connection.accepts(event.payload().storeId())) {
                send(connection, SseEmitter.event()
                        .name("order")
                        .id(String.valueOf(event.payload().notificationId()))
                        .data(event.payload(), MediaType.APPLICATION_JSON));
            }
        }
    }

    private void send(Connection connection, SseEmitter.SseEventBuilder event) {
        try {
            connection.emitter().send(event);
        } catch (IOException | IllegalStateException e) {
            log.debug("실시간 알림 전송 실패 → 연결 정리 userId={}, reason={}", connection.userId(), e.toString());
            remove(connection);
        }
    }

    private void remove(Connection connection) {
        connectionsByUser.computeIfPresent(connection.userId(), (id, list) -> {
            if (list.remove(connection)) {
                connectionCount.decrementAndGet();
            }
            return list.isEmpty() ? null : list;
        });
    }

    private void onDropped() {
        droppedCounter.increment();
        log.warn("실시간 주문 알림 전송 대기열이 가득 차 알림을 버림 (화면은 재연결·주기 조회로 갱신)");
    }

    @Override
    public void start() {
        running = true;
    }

    // 웹 서버보다 먼저 닫아야 graceful shutdown이 열린 SSE를 기다리지 않는다
    @Override
    public void stop() {
        running = false;
        sender.shutdownNow();
        connectionsByUser.values().forEach(list -> list.forEach(c -> {
            try {
                c.emitter().complete();
            } catch (RuntimeException ignored) {
            }
        }));
        connectionsByUser.clear();
        connectionCount.set(0);
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    // 이벤트의 ownerId로 먼저 고르고 매장으로 한 번 더 거른다
    private record Connection(Long userId, Long storeId, SseEmitter emitter) {

        boolean accepts(Long eventStoreId) {
            return storeId == null || storeId.equals(eventStoreId);
        }

        // 같은 사장님과 매장의 연결이 여러 개일 수 있어 객체로 구분한다
        @Override
        public boolean equals(Object o) {
            return this == o;
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(this);
        }
    }
}
