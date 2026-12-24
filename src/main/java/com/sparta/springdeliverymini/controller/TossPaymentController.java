package com.sparta.springdeliverymini.controller;

import com.sparta.springdeliverymini.dto.PaymentResponse;
import com.sparta.springdeliverymini.dto.TossCheckoutRequest;
import com.sparta.springdeliverymini.dto.TossCheckoutResponse;
import com.sparta.springdeliverymini.dto.TossConfigResponse;
import com.sparta.springdeliverymini.dto.TossConfirmRequest;
import com.sparta.springdeliverymini.service.PaymentIdempotencyService;
import com.sparta.springdeliverymini.service.PaymentIdempotencyService.PaymentResult;
import com.sparta.springdeliverymini.service.TossPaymentService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

// 순서: config(사용 여부), checkout(결제창에 넘길 값), 토스 결제창, confirm(서버 승인)
@RestController
@RequestMapping("/api/payments/toss")
@RequiredArgsConstructor
public class TossPaymentController {

    private final TossPaymentService tossPaymentService;
    private final PaymentIdempotencyService paymentIdempotencyService;

    // 키가 없으면 enabled=false이고 화면은 모의 결제를 보여 준다
    @GetMapping("/config")
    public TossConfigResponse config() {
        return tossPaymentService.config();
    }

    // 저장하지 않는다. 결제할 수 없는 주문이면 409
    @PostMapping("/checkout")
    public TossCheckoutResponse checkout(@Valid @RequestBody TossCheckoutRequest request,
                                         Authentication authentication) {
        return tossPaymentService.checkout(request.orderId(), authentication.getName());
    }

    // 화면이 토스 주문번호를 Idempotency-Key로 보내므로 같은 결제를 다시 보내면 처음 응답을 돌려준다
    @PostMapping("/confirm")
    public ResponseEntity<PaymentResponse> confirm(
            @Valid @RequestBody TossConfirmRequest request,
            @RequestHeader(name = PaymentController.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            Authentication authentication) {
        PaymentResult result = paymentIdempotencyService.confirmToss(request, authentication.getName(), idempotencyKey);
        ResponseEntity.BodyBuilder response = ResponseEntity.status(HttpStatus.CREATED);
        if (result.replayed()) {
            response.header(PaymentController.REPLAYED_HEADER, "true");
        }
        return response.body(result.response());
    }
}
