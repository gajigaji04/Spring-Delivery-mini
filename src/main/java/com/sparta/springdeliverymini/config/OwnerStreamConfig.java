package com.sparta.springdeliverymini.config;

import com.sparta.springdeliverymini.event.OwnerOrderStreamRegistry;
import com.sparta.springdeliverymini.scheduler.FixedDelayTask;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

// 실시간 주문 알림의 하트비트.
// BackgroundTaskConfig만 따로 띄우는 테스트가 있어 SSE 의존성이 섞이지 않도록 나눴다
@Configuration
public class OwnerStreamConfig {

    @Bean
    FixedDelayTask ownerStreamHeartbeatTask(OwnerOrderStreamRegistry registry, OwnerStreamProperties properties) {
        return new FixedDelayTask("owner-stream-heartbeat", properties.heartbeat(), registry::sendHeartbeat);
    }
}
