package com.sparta.springdeliverymini.controller;

import lombok.RequiredArgsConstructor;
import com.sparta.springdeliverymini.dto.LatestSettlementDateResponse;
import com.sparta.springdeliverymini.dto.SettlementAggregationFailureResponse;
import com.sparta.springdeliverymini.dto.SettlementReaggregationResponse;
import com.sparta.springdeliverymini.dto.SettlementResponse;
import com.sparta.springdeliverymini.dto.SettlementStatusHistoryResponse;
import com.sparta.springdeliverymini.entity.SettlementAggregationFailureStatus;
import com.sparta.springdeliverymini.entity.SettlementStatus;
import com.sparta.springdeliverymini.service.AdminSettlementService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

// 처리자는 요청으로 받지 않고 토큰의 인증 정보를 쓴다
@RestController
@RequestMapping("/api/admin/settlements")
@RequiredArgsConstructor
public class AdminSettlementController {

    private final AdminSettlementService adminSettlementService;

    @GetMapping
    public List<SettlementResponse> getSettlements(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(required = false) SettlementStatus status,
            Authentication authentication) {
        return adminSettlementService.getSettlements(date, status, authentication.getName());
    }

    // 관리자 화면의 기본 조회 날짜. 정산이 없으면 date는 null
    @GetMapping("/latest-date")
    public LatestSettlementDateResponse getLatestSettlementDate(Authentication authentication) {
        return new LatestSettlementDateResponse(
                adminSettlementService.getLatestSettlementDate(authentication.getName()).orElse(null));
    }

    @PatchMapping("/{id}/confirm")
    public SettlementResponse confirm(@PathVariable Long id, Authentication authentication) {
        return adminSettlementService.confirm(id, authentication.getName());
    }

    @PatchMapping("/{id}/pay")
    public SettlementResponse pay(@PathVariable Long id, Authentication authentication) {
        return adminSettlementService.pay(id, authentication.getName());
    }

    @GetMapping("/{id}/histories")
    public List<SettlementStatusHistoryResponse> getHistories(@PathVariable Long id, Authentication authentication) {
        return adminSettlementService.getHistories(id, authentication.getName());
    }

    // 정산이 없는 매장만 새로 집계한다. storeId가 없으면 그 날짜의 매장 전체
    @PostMapping("/reaggregate")
    public SettlementReaggregationResponse reaggregate(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(required = false) Long storeId,
            Authentication authentication) {
        return adminSettlementService.reaggregate(date, storeId, authentication.getName());
    }

    @GetMapping("/aggregation-failures")
    public List<SettlementAggregationFailureResponse> getAggregationFailures(
            @RequestParam(required = false) SettlementAggregationFailureStatus status,
            Authentication authentication) {
        return adminSettlementService.getAggregationFailures(status, authentication.getName());
    }
}
