package com.sparta.springdeliverymini.controller;

import com.sparta.springdeliverymini.dto.HandleNoteRequest;
import com.sparta.springdeliverymini.dto.PageQuery;
import com.sparta.springdeliverymini.dto.ReconciliationMismatchResponse;
import com.sparta.springdeliverymini.dto.ReconciliationRunResponse;
import com.sparta.springdeliverymini.entity.ReconciliationKind;
import com.sparta.springdeliverymini.entity.ReconciliationMismatchStatus;
import com.sparta.springdeliverymini.service.AdminReconciliationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

// 관리자 대사 (V33 토스, V34 정산) — ADMIN만 접근 가능 (SecurityConfig의 /api/admin/**, Service에서도 한 번 더 확인)
@RestController
@RequestMapping("/api/admin/reconciliations")
@RequiredArgsConstructor
public class AdminReconciliationController {

    private final AdminReconciliationService adminReconciliationService;

    // 하루치 대사 실행 (?kind=SETTLEMENT&date=2026-12-23) — 자동 실행과 같은 처리, 같은 날짜를 여러 번 실행해도 됨
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ReconciliationRunResponse run(@RequestParam(defaultValue = "TOSS") ReconciliationKind kind,
                                         @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                                         Authentication authentication) {
        return adminReconciliationService.run(kind, date, authentication.getName());
    }

    @GetMapping
    public ResponseEntity<List<ReconciliationRunResponse>> getRuns(
            @RequestParam(defaultValue = PageQuery.DEFAULT_PAGE_PARAM) int page,
            @RequestParam(defaultValue = PageQuery.DEFAULT_SIZE_PARAM) int size,
            Authentication authentication) {
        return SliceResponse.of(adminReconciliationService.getRuns(PageQuery.of(page, size), authentication.getName()));
    }

    // 확인한 불일치 닫기 (V34) — 처리 내용 필수, 이미 처리됐으면 409
    @PatchMapping("/mismatches/{id}/close")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void closeMismatch(@PathVariable Long id, @Valid @RequestBody HandleNoteRequest request,
                              Authentication authentication) {
        adminReconciliationService.closeMismatch(id, request.note(), authentication.getName());
    }

    // 불일치 목록 — 기본은 해결되지 않은 것 (?status=OPEN)
    @GetMapping("/mismatches")
    public ResponseEntity<List<ReconciliationMismatchResponse>> getMismatches(
            @RequestParam(defaultValue = "OPEN") ReconciliationMismatchStatus status,
            @RequestParam(defaultValue = PageQuery.DEFAULT_PAGE_PARAM) int page,
            @RequestParam(defaultValue = PageQuery.DEFAULT_SIZE_PARAM) int size,
            Authentication authentication) {
        return SliceResponse.of(adminReconciliationService.getMismatches(status, PageQuery.of(page, size),
                authentication.getName()));
    }
}
