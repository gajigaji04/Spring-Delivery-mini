package com.sparta.springdeliverymini.controller;

import lombok.RequiredArgsConstructor;
import com.sparta.springdeliverymini.dto.PageQuery;
import com.sparta.springdeliverymini.dto.PaymentRequest;
import com.sparta.springdeliverymini.dto.PaymentResponse;
import com.sparta.springdeliverymini.service.PaymentIdempotencyService;
import com.sparta.springdeliverymini.service.PaymentIdempotencyService.PaymentResult;
import com.sparta.springdeliverymini.service.PaymentService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class PaymentController {

    static final String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";
    static final String REPLAYED_HEADER = "Idempotent-Replayed";

    private final PaymentIdempotencyService paymentIdempotencyService;
    private final PaymentService paymentService;

    // 결제 응답을 받지 못했을 때 다시 보내기 전에 현재 상태를 확인하는 용도
    @GetMapping("/payments/{id}")
    public PaymentResponse getPayment(@PathVariable Long id, Authentication authentication) {
        return paymentService.getPayment(id, authentication.getName());
    }

    // 본문은 배열이고 페이지 정보는 응답 헤더로 준다
    @GetMapping("/payments")
    public ResponseEntity<List<PaymentResponse>> getMyPayments(
            @RequestParam(defaultValue = PageQuery.DEFAULT_PAGE_PARAM) int page,
            @RequestParam(defaultValue = PageQuery.DEFAULT_SIZE_PARAM) int size,
            Authentication authentication) {
        return SliceResponse.of(paymentService.getMyPayments(authentication.getName(), PageQuery.of(page, size)));
    }

    // 같은 Idempotency-Key로 다시 보내면 처음 응답을 그대로 돌려준다
    @PostMapping("/payments")
    public ResponseEntity<PaymentResponse> pay(
            @Valid @RequestBody PaymentRequest request,
            @RequestHeader(name = IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            Authentication authentication) {
        PaymentResult result = paymentIdempotencyService.pay(request, authentication.getName(), idempotencyKey);

        // 다시 보낸 요청에도 같은 201과 본문을 주고, 재전송인지는 헤더로 알린다
        ResponseEntity.BodyBuilder response = ResponseEntity.status(HttpStatus.CREATED);
        if (result.replayed()) {
            response.header(REPLAYED_HEADER, "true");
        }
        return response.body(result.response());
    }
}
