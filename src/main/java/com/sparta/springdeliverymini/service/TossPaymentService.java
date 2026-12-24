package com.sparta.springdeliverymini.service;

import com.sparta.springdeliverymini.dto.PaymentResponse;
import com.sparta.springdeliverymini.dto.TossCheckoutResponse;
import com.sparta.springdeliverymini.dto.TossConfigResponse;
import com.sparta.springdeliverymini.dto.TossConfirmRequest;
import com.sparta.springdeliverymini.entity.PgProvider;
import com.sparta.springdeliverymini.exception.ApiException;
import com.sparta.springdeliverymini.exception.ErrorCode;
import com.sparta.springdeliverymini.exception.InvalidOrderStatusException;
import com.sparta.springdeliverymini.pg.TossApiException;
import com.sparta.springdeliverymini.pg.TossPayment;
import com.sparta.springdeliverymini.pg.TossPaymentsClient;
import com.sparta.springdeliverymini.pg.TossUnknownResultException;
import com.sparta.springdeliverymini.service.PaymentIdempotencyService.PaymentResult;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

// 토스 승인 순서를 조립한다. 토스를 기다리는 동안 DB 커넥션을 쥐지 않도록 이 클래스에는 @Transactional을 두지 않는다.
//
// - 시간 초과나 5xx는 실패로 보지 않는다. 조회로 확인하고, 그래도 모르면 503으로 같은 요청을 다시 보내게 한다.
// - 결제 키로 멱등 키를 만들어 재시도해도 승인은 한 번이다. 중복 기록은 DB UNIQUE가 막는다.
// - 승인됐는데 기록할 수 없는 주문(취소됨, 이미 결제됨)이면 보상 취소한다.
// - 고객이 떠나거나 서버가 죽으면 PaymentRecoveryProcessor가 이어서 처리한다.
@Slf4j
@Service
public class TossPaymentService {

    // refused는 이 서비스가 거절한 것(금액 불일치, 취소된 주문), rejected는 토스가 거절한 것이다.
    // error는 승인된 뒤 기록하지 못했을 수 있어 바로 알린다
    static final String METRIC = "payment.confirm";

    private final PaymentService paymentService;
    private final TossPaymentsClient tossPaymentsClient;
    private final PgCancelService pgCancelService;
    private final PaymentAttemptService paymentAttemptService;
    private final MeterRegistry meterRegistry;

    public TossPaymentService(PaymentService paymentService, TossPaymentsClient tossPaymentsClient,
                              PgCancelService pgCancelService, PaymentAttemptService paymentAttemptService,
                              MeterRegistry meterRegistry) {
        this.paymentService = paymentService;
        this.tossPaymentsClient = tossPaymentsClient;
        this.pgCancelService = pgCancelService;
        this.paymentAttemptService = paymentAttemptService;
        this.meterRegistry = meterRegistry;
        for (String result : List.of("approved", "replayed", "rejected", "refused", "blocked", "unknown", "error")) {
            meterRegistry.counter(METRIC, "result", result);
        }
    }

    public TossConfigResponse config() {
        return new TossConfigResponse(tossPaymentsClient.enabled(),
                tossPaymentsClient.enabled() ? tossPaymentsClient.clientKey() : null,
                tossPaymentsClient.mode().name());
    }

    public TossCheckoutResponse checkout(Long orderId, String username) {
        requireEnabled();
        return paymentService.prepareTossCheckout(orderId, username, tossPaymentsClient.clientKey());
    }

    // idempotencyKey, fingerprint는 Idempotency-Key 헤더가 있을 때만 온다
    public PaymentResult confirm(TossConfirmRequest request, String username, String idempotencyKey,
                                 String fingerprint) {
        String result = "error";
        try {
            PaymentResult payment = confirmPayment(request, username, idempotencyKey, fingerprint);
            result = payment.replayed() ? "replayed" : "approved";
            return payment;
        } catch (ApiException e) {
            result = resultOf(e);
            throw e;
        } catch (InvalidOrderStatusException e) {
            result = "refused";
            throw e;
        } finally {
            meterRegistry.counter(METRIC, "result", result).increment();
        }
    }

    private static String resultOf(ApiException e) {
        if (e.getCode() == ErrorCode.PG_RESULT_UNKNOWN) {
            return "unknown";
        }
        if (e.getCode() == ErrorCode.PG_PAYMENT_REJECTED) {
            return "rejected";
        }
        if (e.getCode() == ErrorCode.PG_NOT_CONFIGURED) {
            return "blocked";
        }
        return e.getStatus().is5xxServerError() ? "error" : "refused";
    }

    private PaymentResult confirmPayment(TossConfirmRequest request, String username, String idempotencyKey,
                                         String fingerprint) {
        requireEnabled();

        // 새로 고침이나 재전송이면 처음 결과를 돌려준다
        Optional<PaymentResponse> recorded = paymentService.findTossPayment(
                request.paymentKey(), username, request.orderId());
        if (recorded.isPresent()) {
            return new PaymentResult(recorded.get(), true);
        }

        paymentService.validateTossConfirm(request, username);

        // 승인을 부르기 전에 커밋해 둬야 응답을 못 받아도 복구할 수 있다
        paymentAttemptService.begin(request);
        TossPayment approved = approve(request);

        if (!request.tossOrderId().equals(approved.orderId()) || approved.totalAmount() == null
                || approved.totalAmount() != request.amount().longValue()) {
            log.error("토스 승인 응답이 요청과 다름. 보상 취소 orderId={}, requestAmount={}, approvedAmount={}",
                    request.orderId(), request.amount(), approved.totalAmount());
            compensate(request, "승인 응답 불일치");
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.PAYMENT_AMOUNT_MISMATCH,
                    "승인된 결제가 주문과 맞지 않아 취소했습니다.");
        }

        try {
            return new PaymentResult(
                    paymentService.recordTossPayment(request, username, approved, idempotencyKey, fingerprint), false);
        } catch (ApiException | InvalidOrderStatusException e) {
            // 동시에 온 같은 요청이 먼저 기록했다면 그 결과를 돌려준다
            Optional<PaymentResponse> concurrent = paymentService.findTossPayment(
                    request.paymentKey(), username, request.orderId());
            if (concurrent.isPresent()) {
                return new PaymentResult(concurrent.get(), true);
            }
            log.warn("토스 승인 후 결제 기록 불가. 보상 취소 orderId={}, reason={}", request.orderId(), e.getMessage());
            compensate(request, "주문 상태 변경으로 결제 취소");
            throw e;
        } catch (RuntimeException e) {
            // DB 장애 등으로 기록됐는지 알 수 없으므로 취소하지 않는다. 재시도하면 기록된다
            log.error("토스 승인 후 결제 기록 실패, 재시도 필요 orderId={}, paymentKey={}",
                    request.orderId(), request.paymentKey(), e);
            throw e;
        }
    }

    private TossPayment approve(TossConfirmRequest request) {
        try {
            return requireDone(tossPaymentsClient.confirm(request.paymentKey(), request.tossOrderId(),
                    request.amount(), confirmIdempotencyKey(request)));
        } catch (TossApiException e) {
            if (TossApiException.ALREADY_PROCESSED_PAYMENT.equals(e.code())) {
                // 토스의 멱등 키 보관 기간(15일)이 지난 재시도
                return lookupAfterUncertainConfirm(request);
            }
            if (e.isBlocked()) {
                // 앞서 시간 초과된 같은 승인이 성공했을 수 있어 거절로 끝내지 않는다
                markUnknown(request, "승인 거절 status=" + e.httpStatus() + ", code=" + e.code());
            } else {
                markAttempt(request, () -> paymentAttemptService.rejected(request.paymentKey(), "승인 거절 code=" + e.code()));
            }
            throw rejected(e);
        } catch (TossUnknownResultException e) {
            log.warn("토스 승인 결과 불명, 결제 조회로 확인 orderId={}, cause={}", request.orderId(), e.getMessage());
            return lookupAfterUncertainConfirm(request);
        }
    }

    private TossPayment lookupAfterUncertainConfirm(TossConfirmRequest request) {
        final TossPayment current;
        try {
            current = tossPaymentsClient.getPayment(request.paymentKey());
        } catch (TossApiException | TossUnknownResultException e) {
            log.warn("토스 결제 조회 실패, 결과 불명으로 응답 orderId={}, cause={}", request.orderId(), e.getMessage());
            markUnknown(request, "승인 결과 불명, 조회 실패: " + e.getMessage());
            throw unknownResult();
        }
        if (current.isDone()) {
            return current;
        }
        if (current.isClosedWithoutApproval()) {
            markAttempt(request, () -> paymentAttemptService.rejected(request.paymentKey(), "조회 결과 " + current.status()));
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.PG_PAYMENT_REJECTED,
                    "결제가 승인되지 않았습니다. 결제를 다시 시도해 주세요. (상태: " + current.status() + ")");
        }
        // READY, IN_PROGRESS는 아직 처리 중일 수 있다
        markUnknown(request, "승인 결과 불명, 조회 상태 " + current.status());
        throw unknownResult();
    }

    private TossPayment requireDone(TossPayment payment) {
        if (!payment.isDone()) {
            log.warn("토스 승인 응답 상태가 DONE이 아님 status={}", payment.status());
            throw unknownResult();
        }
        return payment;
    }

    private void markUnknown(TossConfirmRequest request, String error) {
        markAttempt(request, () -> paymentAttemptService.unknown(request.paymentKey(), error));
    }

    // 갱신에 실패해도 고객 응답은 바꾸지 않는다. 행이 REQUESTED로 남아 복구 작업이 확인한다
    private void markAttempt(TossConfirmRequest request, Runnable update) {
        try {
            update.run();
        } catch (RuntimeException e) {
            log.warn("승인 시도 상태 갱신 실패 orderId={}", request.orderId(), e);
        }
    }

    private void compensate(TossConfirmRequest request, String reason) {
        pgCancelService.requestCompensation(PgProvider.TOSS, request.paymentKey(), request.amount(), reason);
    }

    private void requireEnabled() {
        if (!tossPaymentsClient.enabled()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, ErrorCode.PG_NOT_CONFIGURED,
                    "토스페이먼츠 결제가 설정되지 않았습니다.");
        }
    }

    // 토스 멱등 키는 최대 300자, 결제 키는 최대 200자
    static String confirmIdempotencyKey(TossConfirmRequest request) {
        return "confirm-" + request.paymentKey();
    }

    private static ApiException rejected(TossApiException e) {
        // 시크릿 키 문제는 고객이 해결할 수 없으므로 503
        if (e.httpStatus() == 401 || e.httpStatus() == 0) {
            log.error("토스 인증 실패, 키 설정 확인 필요 code={}", e.code());
            return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, ErrorCode.PG_NOT_CONFIGURED,
                    "결제 설정 오류로 결제를 진행할 수 없습니다. (결제되지 않았습니다)");
        }
        String detail = e.tossMessage() == null ? "" : " (" + e.tossMessage() + ")";
        return new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.PG_PAYMENT_REJECTED,
                "결제가 승인되지 않았습니다." + detail);
    }

    private static ApiException unknownResult() {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, ErrorCode.PG_RESULT_UNKNOWN,
                "결제 결과를 확인하지 못했습니다. 결제창을 다시 열지 말고 잠시 후 같은 요청으로 다시 확인해 주세요.");
    }
}
