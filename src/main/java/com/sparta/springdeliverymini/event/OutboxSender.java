package com.sparta.springdeliverymini.event;

import com.sparta.springdeliverymini.entity.OutboxEvent;

import java.util.concurrent.CompletableFuture;

// 이벤트를 전달하는 방법. 기본은 Kafka이고, 무료 배포는 같은 프로세스에서 바로 호출한다.
// batch의 다른 이벤트를 계속 처리할 수 있도록 실패해도 예외를 던지지 않고 실패한 Future를 돌려준다
public interface OutboxSender {

    CompletableFuture<?> send(OutboxEvent event);
}
