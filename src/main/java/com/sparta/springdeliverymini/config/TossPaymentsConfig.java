package com.sparta.springdeliverymini.config;

import com.sparta.springdeliverymini.scheduler.FixedDelayTask;
import com.sparta.springdeliverymini.service.PaymentRecoveryProcessor;
import com.sparta.springdeliverymini.service.PgCancelProcessor;
import com.sparta.springdeliverymini.service.ReconciliationService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

// 토스 취소 재시도, 승인 복구, 일 대사 주기 작업.
// BackgroundTaskConfig만 띄우는 테스트에 토스 빈이 끌려 들어가지 않도록 나눴다.
@Configuration
public class TossPaymentsConfig {

    @Bean
    @ConditionalOnProperty(name = "toss.payments.cancel.enabled", havingValue = "true", matchIfMissing = true)
    FixedDelayTask pgCancelRetryTask(PgCancelProcessor processor, TossPaymentsProperties properties) {
        return new FixedDelayTask("pg-cancel-retry", properties.cancel().fixedDelay(), processor::processDue);
    }

    @Bean
    @ConditionalOnProperty(name = "toss.payments.recovery.enabled", havingValue = "true", matchIfMissing = true)
    FixedDelayTask paymentRecoveryTask(PaymentRecoveryProcessor processor, PaymentRecoveryProperties properties) {
        return new FixedDelayTask("payment-recovery", properties.fixedDelay(), processor::processDue);
    }

    // 대사는 행을 나눠 가지는 방식이 아니라 하루치를 통째로 비교하므로 분산 락 사용 (ReconciliationService)
    @Bean
    @ConditionalOnProperty(name = "toss.payments.reconciliation.enabled", havingValue = "true", matchIfMissing = true)
    FixedDelayTask reconciliationTask(ReconciliationService service, ReconciliationProperties properties) {
        return new FixedDelayTask("toss-reconciliation", properties.fixedDelay(), service::reconcileDue);
    }
}
