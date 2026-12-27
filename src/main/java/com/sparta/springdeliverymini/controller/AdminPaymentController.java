package com.sparta.springdeliverymini.controller;

import lombok.RequiredArgsConstructor;
import com.sparta.springdeliverymini.dto.AdminPaymentResponse;
import com.sparta.springdeliverymini.dto.PageQuery;
import com.sparta.springdeliverymini.dto.PartialRefundRequest;
import com.sparta.springdeliverymini.dto.PaymentRefundResponse;
import com.sparta.springdeliverymini.dto.PaymentResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import com.sparta.springdeliverymini.entity.PaymentStatus;
import com.sparta.springdeliverymini.service.AdminPaymentService;
import com.sparta.springdeliverymini.service.AdminPaymentService.RefundResult;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/admin/payments")
@RequiredArgsConstructor
public class AdminPaymentController {

    private final AdminPaymentService adminPaymentService;

    // status가 없으면 모든 상태. 최근 결제부터 보여 준다
    @GetMapping
    public ResponseEntity<List<AdminPaymentResponse>> getPayments(
            @RequestParam(required = false) PaymentStatus status,
            @RequestParam(defaultValue = PageQuery.DEFAULT_PAGE_PARAM) int page,
            @RequestParam(defaultValue = PageQuery.DEFAULT_SIZE_PARAM) int size,
            Authentication authentication) {
        return SliceResponse.of(adminPaymentService.getPayments(status, PageQuery.of(page, size),
                authentication.getName()));
    }

    // 남은 금액을 모두 환불한다. 배달 전 주문은 고객이 주문 취소로 처리한다
    @PatchMapping("/{id}/refund")
    public PaymentResponse refund(@PathVariable Long id, Authentication authentication) {
        return adminPaymentService.refund(id, authentication.getName());
    }

    // 남은 금액 안에서 여러 번 할 수 있다. 같은 Idempotency-Key로 다시 보내면 이미 처리한 환불을 돌려준다
    @PostMapping("/{id}/refunds")
    public ResponseEntity<PaymentRefundResponse> partialRefund(
            @PathVariable Long id,
            @Valid @RequestBody PartialRefundRequest request,
            @RequestHeader(name = PaymentController.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            Authentication authentication) {
        RefundResult result = adminPaymentService.partialRefund(
                id, request.amount(), request.reason(), authentication.getName(), idempotencyKey);

        ResponseEntity.BodyBuilder response = ResponseEntity.status(HttpStatus.CREATED);
        if (result.replayed()) {
            response.header(PaymentController.REPLAYED_HEADER, "true");
        }
        return response.body(result.refund());
    }
}
