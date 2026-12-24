package com.sparta.springdeliverymini.service;

import com.sparta.springdeliverymini.entity.Payment;
import com.sparta.springdeliverymini.entity.PaymentAttempt;
import com.sparta.springdeliverymini.entity.PaymentRefund;
import com.sparta.springdeliverymini.entity.PgCancelRequest;
import com.sparta.springdeliverymini.entity.PgProvider;
import com.sparta.springdeliverymini.repository.PaymentAttemptRepository;
import com.sparta.springdeliverymini.repository.PgCancelRequestRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Optional;

// 토스 취소 요청을 업무 트랜잭션과 함께 저장한다. 실제 호출은 커밋된 뒤 PgCancelDispatcher가 한다.
// 커밋 전에 부르면 롤백됐을 때 주문은 그대로인데 돈만 돌려주게 된다.
@Slf4j
@Service
@RequiredArgsConstructor
public class PgCancelService {

    private final PgCancelRequestRepository pgCancelRequestRepository;
    private final PaymentAttemptRepository paymentAttemptRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;

    public record PgCancelRequested(Long requestId) {
    }

    // 주문 취소에 따른 전액 취소
    @Transactional(propagation = Propagation.MANDATORY)
    public void requestCancel(Payment payment, String reason) {
        PgCancelRequest request = pgCancelRequestRepository.save(
                PgCancelRequest.forPayment(payment, reason, LocalDateTime.now(clock)));
        log.info("PG 취소 요청 기록 requestId={}, paymentId={}, amount={}", request.getId(), payment.getId(),
                payment.getAmount());
        eventPublisher.publishEvent(new PgCancelRequested(request.getId()));
    }

    // 관리자 환불. refund가 먼저 저장돼 있어야 한다 (FK)
    @Transactional(propagation = Propagation.MANDATORY)
    public void requestRefundCancel(PaymentRefund refund) {
        PgCancelRequest request = pgCancelRequestRepository.save(
                PgCancelRequest.forRefund(refund, LocalDateTime.now(clock)));
        log.info("PG 부분 취소 요청 기록 requestId={}, refundId={}, amount={}, balanceAfter={}", request.getId(),
                refund.getId(), request.getAmount(), request.getBalanceAfter());
        eventPublisher.publishEvent(new PgCancelRequested(request.getId()));
    }

    // 승인은 됐지만 결제로 기록하지 못한 돈을 돌려준다. 실패한 기록 트랜잭션과 따로 커밋해야 해서 REQUIRES_NEW.
    // 그 사이 결제로 기록됐으면 취소하지 않고 false를 돌려준다
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean requestCompensation(PgProvider provider, String paymentKey, long amount, String reason) {
        Optional<PaymentAttempt> attempt = paymentAttemptRepository.findByPaymentKeyForUpdate(paymentKey);
        if (attempt.filter(PaymentAttempt::isRecorded).isPresent()) {
            log.info("이미 결제로 기록된 승인이라 보상 취소하지 않음 attemptId={}", attempt.get().getId());
            return false;
        }
        attempt.ifPresent(a -> a.markCompensated(LocalDateTime.now(clock)));
        if (pgCancelRequestRepository.findByPaymentKeyAndPaymentRefundIsNull(paymentKey).isPresent()) {
            return true;
        }
        PgCancelRequest request = pgCancelRequestRepository.save(
                PgCancelRequest.compensation(provider, paymentKey, amount, reason, LocalDateTime.now(clock)));
        // 결제 행이 없어 운영자가 토스에서 찾을 단서는 결제 키뿐이다
        log.warn("PG 보상 취소 요청 기록 requestId={}, amount={}, paymentKey={}", request.getId(), amount, paymentKey);
        eventPublisher.publishEvent(new PgCancelRequested(request.getId()));
        return true;
    }
}
