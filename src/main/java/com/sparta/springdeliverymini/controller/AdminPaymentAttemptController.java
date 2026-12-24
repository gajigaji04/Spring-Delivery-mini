package com.sparta.springdeliverymini.controller;

import com.sparta.springdeliverymini.dto.HandleNoteRequest;
import com.sparta.springdeliverymini.dto.PageQuery;
import com.sparta.springdeliverymini.dto.PaymentAttemptResponse;
import com.sparta.springdeliverymini.entity.PaymentAttemptStatus;
import com.sparta.springdeliverymini.service.AdminPaymentAttemptService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

// 자동으로 판단하지 못한 토스 승인을 관리자가 처리한다
@RestController
@RequestMapping("/api/admin/payment-attempts")
@RequiredArgsConstructor
public class AdminPaymentAttemptController {

    private final AdminPaymentAttemptService adminPaymentAttemptService;

    @GetMapping
    public ResponseEntity<List<PaymentAttemptResponse>> getAttempts(
            @RequestParam(defaultValue = "NEEDS_REVIEW") PaymentAttemptStatus status,
            @RequestParam(defaultValue = PageQuery.DEFAULT_PAGE_PARAM) int page,
            @RequestParam(defaultValue = PageQuery.DEFAULT_SIZE_PARAM) int size,
            Authentication authentication) {
        return SliceResponse.of(adminPaymentAttemptService.getAttempts(status, PageQuery.of(page, size),
                authentication.getName()));
    }

    // 결과는 다음 복구 주기에 반영된다
    @PatchMapping("/{id}/recheck")
    public PaymentAttemptResponse recheck(@PathVariable Long id, Authentication authentication) {
        return adminPaymentAttemptService.recheck(id, authentication.getName());
    }

    @PatchMapping("/{id}/close")
    public PaymentAttemptResponse close(@PathVariable Long id, @Valid @RequestBody HandleNoteRequest request,
                                        Authentication authentication) {
        return adminPaymentAttemptService.close(id, request.note(), authentication.getName());
    }
}
