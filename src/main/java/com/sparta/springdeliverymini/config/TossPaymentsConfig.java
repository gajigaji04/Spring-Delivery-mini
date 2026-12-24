package com.sparta.springdeliverymini.config;

import com.sparta.springdeliverymini.scheduler.FixedDelayTask;
import com.sparta.springdeliverymini.service.PaymentRecoveryProcessor;
import com.sparta.springdeliverymini.service.PgCancelProcessor;
import com.sparta.springdeliverymini.service.ReconciliationService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

// PG 결제 취소 재시도(V20)·결과를 모르는 승인 복구(V32)·일 대사(V33) 주기 작업 — 전용 스레드(scheduler.FixedDelayTask)
// BackgroundTaskConfig에 두지 않는 이유: 그 설정만 띄우는 테스트(NotificationSenderConfigTest)에 PG 빈이 끌려 들어가지 않도록
// enabled=false면 빈을 만들지 않음(test 프로필) — 커밋 직후 1회 시도는 그대로
// 여러 인스턴스가 함께 켜져 있어도 대상 행을 SKIP LOCKED + 임대 시각으로 나눠 가지므로 분산 락이 필요 없음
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
