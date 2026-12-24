package com.sparta.springdeliverymini.controller;

import lombok.RequiredArgsConstructor;
import com.sparta.springdeliverymini.dto.OrderResponse;
import com.sparta.springdeliverymini.dto.OwnerSettlementDetailResponse;
import com.sparta.springdeliverymini.dto.OwnerSettlementListResponse;
import com.sparta.springdeliverymini.dto.PageQuery;
import com.sparta.springdeliverymini.dto.StoreCreateRequest;
import com.sparta.springdeliverymini.dto.StoreResponse;
import com.sparta.springdeliverymini.dto.StoreSettlementResponse;
import com.sparta.springdeliverymini.dto.StoreUpdateRequest;
import com.sparta.springdeliverymini.entity.SettlementStatus;
import com.sparta.springdeliverymini.service.OrderService;
import com.sparta.springdeliverymini.service.OwnerSettlementService;
import com.sparta.springdeliverymini.service.SettlementService;
import com.sparta.springdeliverymini.service.StoreService;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/stores")
@RequiredArgsConstructor
public class StoreController {

    private final StoreService storeService;
    private final OrderService orderService;
    private final SettlementService settlementService;
    private final OwnerSettlementService ownerSettlementService;

    @PostMapping
    public ResponseEntity<StoreResponse> createStore(
            @Valid @RequestBody StoreCreateRequest request,
            Authentication authentication) {
        StoreResponse store = storeService.createStore(request, authentication.getName());

        return ResponseEntity.status(HttpStatus.CREATED).body(store);
    }

    @PutMapping("/{id}")
    public StoreResponse updateStore(
            @PathVariable Long id,
            @Valid @RequestBody StoreUpdateRequest request,
            Authentication authentication) {
        return storeService.updateStore(id, request, authentication.getName());
    }

    // 본문은 배열이고 페이지 정보는 응답 헤더로 준다
    @GetMapping
    public ResponseEntity<List<StoreResponse>> getStores(
            @RequestParam(defaultValue = PageQuery.DEFAULT_PAGE_PARAM) int page,
            @RequestParam(defaultValue = PageQuery.DEFAULT_SIZE_PARAM) int size) {
        return SliceResponse.of(storeService.getStores(PageQuery.of(page, size)));
    }

    @GetMapping("/{id}")
    public StoreResponse getStore(@PathVariable Long id) {
        return storeService.getStore(id);
    }

    @GetMapping("/{id}/orders")
    public ResponseEntity<List<OrderResponse>> getStoreOrders(
            @PathVariable Long id,
            @RequestParam(defaultValue = PageQuery.DEFAULT_PAGE_PARAM) int page,
            @RequestParam(defaultValue = PageQuery.DEFAULT_SIZE_PARAM) int size,
            Authentication authentication) {
        return SliceResponse.of(orderService.getStoreOrders(id, authentication.getName(), PageQuery.of(page, size)));
    }

    // from과 to를 모두 포함한다
    @GetMapping("/{id}/settlements")
    public StoreSettlementResponse getStoreSettlement(
            @PathVariable Long id,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            Authentication authentication) {
        return settlementService.getStoreSettlement(id, from, to, authentication.getName());
    }

    // 실제 지급액과 이월이 담긴 일 정산 기록. 최대 31일
    @GetMapping("/{id}/daily-settlements")
    public OwnerSettlementListResponse getDailySettlements(
            @PathVariable Long id,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) SettlementStatus status,
            Authentication authentication) {
        return ownerSettlementService.getDailySettlements(id, from, to, status, authentication.getName());
    }

    @GetMapping("/{id}/daily-settlements/{settlementId}")
    public OwnerSettlementDetailResponse getDailySettlement(
            @PathVariable Long id,
            @PathVariable Long settlementId,
            Authentication authentication) {
        return ownerSettlementService.getDailySettlement(id, settlementId, authentication.getName());
    }
}
