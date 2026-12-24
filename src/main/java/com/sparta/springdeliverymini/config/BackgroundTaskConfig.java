package com.sparta.springdeliverymini.config;

import com.sparta.springdeliverymini.event.LoggingNotificationSender;
import com.sparta.springdeliverymini.event.NotificationDispatcher;
import com.sparta.springdeliverymini.event.NotificationSender;
import com.sparta.springdeliverymini.event.SlackNotificationSender;
import com.sparta.springdeliverymini.maintenance.RetentionCleaner;
import com.sparta.springdeliverymini.scheduler.FixedDelayTask;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.ObjectMapper;

// 알림 발송과 보관 기간 정리를 각각 전용 스레드에서 주기적으로 실행한다.
// 대상 행을 SKIP LOCKED로 나눠 가지므로 서버가 여러 대여도 분산 락이 필요 없다
@Configuration
public class BackgroundTaskConfig {

    @Bean
    @ConditionalOnProperty(name = "notification.dispatcher.enabled", havingValue = "true", matchIfMissing = true)
    FixedDelayTask notificationDispatchTask(NotificationDispatcher dispatcher, NotificationProperties properties) {
        return new FixedDelayTask("notification-dispatcher", properties.dispatcher().fixedDelay(),
                dispatcher::dispatchPending);
    }

    // 테스트가 가짜 발송기를 등록했으면 만들지 않는다
    @Bean
    @ConditionalOnMissingBean(NotificationSender.class)
    NotificationSender notificationSender(NotificationProperties properties, ObjectMapper objectMapper) {
        return switch (properties.sender()) {
            case LOG -> new LoggingNotificationSender();
            case SLACK -> SlackNotificationSender.create(properties.slack(), objectMapper);
        };
    }

    @Bean
    @ConditionalOnProperty(name = "retention.enabled", havingValue = "true", matchIfMissing = true)
    FixedDelayTask retentionCleanupTask(RetentionCleaner cleaner, RetentionProperties properties) {
        return new FixedDelayTask("retention-cleaner", properties.fixedDelay(), cleaner::cleanUp);
    }
}
