package com.sparta.springdeliverymini.config;

import com.sparta.springdeliverymini.scheduler.FixedDelayTask;
import com.sparta.springdeliverymini.service.SettlementReconciliationService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

// 정산 대사 주기 작업. 토스 설정과 무관하게 돌아야 해서 TossPaymentsConfig와 나눴다.
@Configuration
public class SettlementReconciliationConfig {

    @Bean
    @ConditionalOnProperty(name = "settlement.reconciliation.enabled", havingValue = "true", matchIfMissing = true)
    FixedDelayTask settlementReconciliationTask(SettlementReconciliationService service,
                                                SettlementReconciliationProperties properties) {
        return new FixedDelayTask("settlement-reconciliation", properties.fixedDelay(), service::reconcileDue);
    }
}
