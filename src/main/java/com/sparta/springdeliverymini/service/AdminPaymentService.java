package com.sparta.springdeliverymini.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import com.sparta.springdeliverymini.dto.AdminPaymentResponse;
import com.sparta.springdeliverymini.dto.PageQuery;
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
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.domain.SliceImpl;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

// 결제 목록과 배달완료 주문의 전액, 부분 환불. 정산은 여기서 고치지 않고 다음 정산에서 차감한다
@Slf4j
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class AdminPaymentService {

    private static final Sort NEWEST_FIRST = Sort.by(Sort.Direction.DESC, "id");

    private final PaymentRepository paymentRepository;
    private final UserRepository userRepository;
    private final Clock clock;
    private final OutboxEventRecorder outboxEventRecorder;
    private final PgCancelService pgCancelService;
    private final PaymentRefundRepository paymentRefundRepository;
    private final DemoAdminScope demoAdminScope;

    // replayed는 같은 키로 이미 처리한 환불을 돌려준 경우
    public record RefundResult(PaymentRefundResponse refund, boolean replayed) {
    }

    // status가 없으면 모든 상태
    public Slice<AdminPaymentResponse> getPayments(PaymentStatus status, PageQuery pageQuery, String username) {
        User admin = validateAdmin(username);
        Set<PaymentStatus> statuses = status == null ? EnumSet.allOf(PaymentStatus.class) : EnumSet.of(status);
        Pageable pageable = pageQuery.toPageable(NEWEST_FIRST);
        if (!demoAdminScope.isDemoAdmin(admin)) {
            return paymentRepository.findAllByStatusIn(statuses, pageable).map(AdminPaymentResponse::from);
        }
        Set<Long> storeIds = demoAdminScope.demoStoreIds();
        if (storeIds.isEmpty()) {
            return new SliceImpl<>(List.of());
        }
        return paymentRepository.findAllByStatusInAndOrderStoreIdIn(statuses, storeIds, pageable)
                .map(AdminPaymentResponse::from);
    }

    // 남은 금액을 모두 환불한다
    @Transactional
    public PaymentResponse refund(Long paymentId, String username) {
        User admin = validateAdmin(username);
        Payment payment = lockPayment(paymentId);
        demoAdminScope.requireStore(admin, payment.getOrder().getStore().getId());
        refundAndRecord(payment, payment.refundableAmount(), "관리자 환불", admin, null);
        return PaymentResponse.from(payment);
    }

    @Transactional
    public PaymentRefundResponse partialRefund(Long paymentId, long amount, String reason, String username) {
        return partialRefund(paymentId, amount, reason, username, null).refund();
    }

    // 같은 결제에 같은 idempotencyKey로 다시 보내면 이미 처리한 환불을 돌려준다
    @Transactional
    public RefundResult partialRefund(Long paymentId, long amount, String reason, String username,
                                      String idempotencyKey) {
        User admin = validateAdmin(username);
        if (idempotencyKey != null) {
            OrderService.requireValidKey(idempotencyKey);
        }
        Payment payment = lockPayment(paymentId);
        demoAdminScope.requireStore(admin, payment.getOrder().getStore().getId());
        // 처음 요청으로 전액이 환불됐어도 재시도는 성공해야 하므로 남은 금액보다 먼저 확인한다
        if (idempotencyKey != null) {
            Optional<PaymentRefund> existing =
                    paymentRefundRepository.findByPaymentIdAndIdempotencyKey(paymentId, idempotencyKey);
            if (existing.isPresent()) {
                if (!existing.get().isSameRequest(amount, reason)) {
                    throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, ErrorCode.IDEMPOTENCY_KEY_REUSED,
                            "같은 Idempotency-Key로 다른 환불을 보낼 수 없습니다.");
                }
                return new RefundResult(PaymentRefundResponse.of(existing.get()), true);
            }
        }
        // 이미 끝난 결제면 금액 오류 대신 엔티티가 409로 알려 준다
        boolean refundable = payment.getStatus() == PaymentStatus.COMPLETED
                || payment.getStatus() == PaymentStatus.PARTIALLY_REFUNDED;
        if (refundable && amount > payment.refundableAmount()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.INVALID_REFUND_AMOUNT,
                    "환불 금액이 남은 결제 금액(" + payment.refundableAmount() + "원)을 넘습니다.");
        }
        PaymentRefund refund = refundAndRecord(payment, amount, reason, admin, idempotencyKey);
        return new RefundResult(PaymentRefundResponse.of(refund), false);
    }

    // 동시에 환불해도 남은 금액을 넘지 않도록 행을 잠근다. JOIN하면 주문 행까지 잠기므로 주문은 함께 조회하지 않는다
    private Payment lockPayment(Long paymentId) {
        return paymentRepository.findByIdForUpdate(paymentId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ErrorCode.PAYMENT_NOT_FOUND, "결제가 없습니다."));
    }

    private PaymentRefund refundAndRecord(Payment payment, long amount, String reason, User admin,
                                          String idempotencyKey) {
        PaymentStatus before = payment.getStatus();
        PaymentRefund refund = payment.refund(amount, reason, LocalDateTime.now(clock), admin);
        refund.identifyRequest(idempotencyKey);
        paymentRefundRepository.save(refund);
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
            throw new ApiException(HttpStatus.FORBIDDEN, "관리자만 결제를 조회하고 환불할 수 있습니다.");
        }
        return currentUser;
    }
}
