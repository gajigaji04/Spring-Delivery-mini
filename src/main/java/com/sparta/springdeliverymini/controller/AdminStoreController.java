package com.sparta.springdeliverymini.controller;

import lombok.RequiredArgsConstructor;
import com.sparta.springdeliverymini.dto.AdminStoreFeeRateResponse;
import com.sparta.springdeliverymini.dto.StoreFeeRateRequest;
import com.sparta.springdeliverymini.service.AdminStoreService;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/stores")
@RequiredArgsConstructor
public class AdminStoreController {

    private final AdminStoreService adminStoreService;

    // 0.03이면 3%. 이후 결제부터 적용한다
    @PutMapping("/{id}/fee-rate")
    public AdminStoreFeeRateResponse changeFeeRate(
            @PathVariable Long id,
            @Valid @RequestBody StoreFeeRateRequest request,
            Authentication authentication) {
        return adminStoreService.changeFeeRate(id, request.feeRate(), authentication.getName());
    }

    // 이후 결제는 공통 수수료율을 쓴다
    @DeleteMapping("/{id}/fee-rate")
    public AdminStoreFeeRateResponse clearFeeRate(
            @PathVariable Long id,
            Authentication authentication) {
        return adminStoreService.clearFeeRate(id, authentication.getName());
    }
}
