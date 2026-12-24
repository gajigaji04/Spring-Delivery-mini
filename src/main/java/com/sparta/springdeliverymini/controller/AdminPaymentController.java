package com.sparta.springdeliverymini.controller;

import lombok.RequiredArgsConstructor;
import com.sparta.springdeliverymini.dto.PartialRefundRequest;
import com.sparta.springdeliverymini.dto.PaymentRefundResponse;
import com.sparta.springdeliverymini.dto.PaymentResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import com.sparta.springdeliverymini.service.AdminPaymentService;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/payments")
@RequiredArgsConstructor
public class AdminPaymentController {

    private final AdminPaymentService adminPaymentService;

    // 남은 금액을 모두 환불한다. 배달 전 주문은 고객이 주문 취소로 처리한다
    @PatchMapping("/{id}/refund")
    public PaymentResponse refund(@PathVariable Long id, Authentication authentication) {
        return adminPaymentService.refund(id, authentication.getName());
    }

    // 남은 금액 안에서 여러 번 할 수 있다
    @PostMapping("/{id}/refunds")
    public ResponseEntity<PaymentRefundResponse> partialRefund(@PathVariable Long id,
                                                               @Valid @RequestBody PartialRefundRequest request,
                                                               Authentication authentication) {
        return ResponseEntity.status(HttpStatus.CREATED).body(adminPaymentService.partialRefund(
                id, request.amount(), request.reason(), authentication.getName()));
    }
}
