package com.sparta.springdeliverymini.pg;

import com.sparta.springdeliverymini.config.TossPaymentsProperties;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

// 토스 코어 API. toss.payments.mode가 real이면 토스 테스트 서버, fake면 메모리에서 흉내 내는 구현을 쓴다.
// TossApiException은 거절이 확정된 것이고, TossUnknownResultException은 처리됐는지 모르는 것이라 조회로 확인해야 한다.
public interface TossPaymentsClient {

    boolean enabled();

    // 브라우저 결제창용 공개 키 (fake면 의미 없는 고정 값)
    String clientKey();

    TossPaymentsProperties.Mode mode();

    TossPayment confirm(String paymentKey, String orderId, long amount, String idempotencyKey);

    TossPayment getPayment(String paymentKey);

    // cancelAmount가 null이면 전액 취소
    TossPayment cancel(String paymentKey, String cancelReason, Long cancelAmount, String idempotencyKey);

    // startingAfter는 앞 페이지 마지막 거래의 transactionKey, 첫 페이지는 null
    List<TossTransaction> getTransactions(LocalDateTime start, LocalDateTime end, String startingAfter, int limit,
                                          Duration timeout);
}
