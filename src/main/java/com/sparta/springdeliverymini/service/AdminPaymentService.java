package com.sparta.springdeliverymini.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import com.sparta.springdeliverymini.dto.PaymentRefundResponse;
import com.sparta.springdeliverymini.dto.PaymentResponse;
import com.sparta.springdeliverymini.entity.Payment;
import com.sparta.springdeliverymini.entity.PaymentRefund;
import com.sparta.springdeliverymini.entity.PaymentStatus;
import com.sparta.springdeliverymini.entity.Role;
import com.sparta.springdeliverymini.entity.User;
import com.sparta.springdeliverymini.event.OutboxEventRecorder;
import com.sparta.springdeliverymini.exception.ApiException;
import com.sparta.springdeliverymini.exception.ErrorCode;
import com.sparta.springdeliverymini.repository.PaymentRefundRepository;
import com.sparta.springdeliverymini.repository.PaymentRepository;
import com.sparta.springdeliverymini.repository.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;

// 배달완료 주문의 전액, 부분 환불. 정산은 여기서 고치지 않고 다음 정산에서 차감한다
@Slf4j
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class AdminPaymentService {

    private final PaymentRepository paymentRepository;
    private final UserRepository userRepository;
    private final Clock clock;
    private final OutboxEventRecorder outboxEventRecorder;
    private final PgCancelService pgCancelService;
    private final PaymentRefundRepository paymentRefundRepository;
    private final DemoAdminScope demoAdminScope;

    // 남은 금액을 모두 환불한다
    @Transactional
    public PaymentResponse refund(Long paymentId, String username) {
        User admin = validateAdmin(username);
        Payment payment = lockPayment(paymentId);
        demoAdminScope.requireStore(admin, payment.getOrder().getStore().getId());
        refundAndRecord(payment, payment.refundableAmount(), "관리자 환불", admin);
        return PaymentResponse.from(payment);
    }

    @Transactional
    public PaymentRefundResponse partialRefund(Long paymentId, long amount, String reason, String username) {
        User admin = validateAdmin(username);
        Payment payment = lockPayment(paymentId);
        demoAdminScope.requireStore(admin, payment.getOrder().getStore().getId());
        // 이미 끝난 결제면 금액 오류 대신 엔티티가 409로 알려 준다
        boolean refundable = payment.getStatus() == PaymentStatus.COMPLETED
                || payment.getStatus() == PaymentStatus.PARTIALLY_REFUNDED;
        if (refundable && amount > payment.refundableAmount()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.INVALID_REFUND_AMOUNT,
                    "환불 금액이 남은 결제 금액(" + payment.refundableAmount() + "원)을 넘습니다.");
        }
        PaymentRefund refund = refundAndRecord(payment, amount, reason, admin);
        return PaymentRefundResponse.of(refund);
    }

    // 동시에 환불해도 남은 금액을 넘지 않도록 행을 잠근다. JOIN하면 주문 행까지 잠기므로 주문은 함께 조회하지 않는다
    private Payment lockPayment(Long paymentId) {
        return paymentRepository.findByIdForUpdate(paymentId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ErrorCode.PAYMENT_NOT_FOUND, "결제가 없습니다."));
    }

    private PaymentRefund refundAndRecord(Payment payment, long amount, String reason, User admin) {
        PaymentStatus before = payment.getStatus();
        PaymentRefund refund = paymentRefundRepository.save(
                payment.refund(amount, reason, LocalDateTime.now(clock), admin));
        // 알림에는 이번에 환불한 금액이 들어간다
        outboxEventRecorder.paymentRefunded(refund);
        // 토스에도 이번 환불 금액만큼 취소를 요청한다. 호출은 커밋된 뒤에 한다
        if (payment.isGatewayPayment()) {
            pgCancelService.requestRefundCancel(refund);
        }
        log.info("결제 환불 paymentId={}, orderId={}, refundId={}, amount={}, refundedTotal={}/{}, status={}->{}",
                payment.getId(), payment.getOrder().getId(), refund.getId(), refund.getAmount(),
                payment.getRefundedAmount(), payment.getAmount(), before, payment.getStatus());
        return refund;
    }

    // 토큰을 발급한 뒤 역할이 바뀌었을 수 있어 DB에서 다시 확인한다
    private User validateAdmin(String username) {
        User currentUser = userRepository.findByUsername(username)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "존재하지 않는 회원입니다."));
        if (currentUser.getRole() != Role.ADMIN) {
            throw new ApiException(HttpStatus.FORBIDDEN, "관리자만 환불할 수 있습니다.");
        }
        return currentUser;
    }
}
