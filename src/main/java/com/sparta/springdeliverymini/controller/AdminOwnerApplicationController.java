package com.sparta.springdeliverymini.controller;

import com.sparta.springdeliverymini.dto.OwnerApplicationRejectRequest;
import com.sparta.springdeliverymini.dto.OwnerApplicationResponse;
import com.sparta.springdeliverymini.dto.PageQuery;
import com.sparta.springdeliverymini.entity.OwnerApplicationStatus;
import com.sparta.springdeliverymini.service.OwnerApplicationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/admin/owner-applications")
@RequiredArgsConstructor
public class AdminOwnerApplicationController {

    private final OwnerApplicationService ownerApplicationService;

    // 기본은 처리할 REQUESTED이고 오래된 신청부터 보여 준다
    @GetMapping
    public ResponseEntity<List<OwnerApplicationResponse>> getApplications(
            @RequestParam(defaultValue = "REQUESTED") OwnerApplicationStatus status,
            @RequestParam(defaultValue = PageQuery.DEFAULT_PAGE_PARAM) int page,
            @RequestParam(defaultValue = PageQuery.DEFAULT_SIZE_PARAM) int size,
            Authentication authentication) {
        return SliceResponse.of(ownerApplicationService.getApplications(
                status, PageQuery.of(page, size), authentication.getName()));
    }

    // 대기 중이 아니면 409
    @PatchMapping("/{id}/approve")
    public OwnerApplicationResponse approve(@PathVariable Long id, Authentication authentication) {
        return ownerApplicationService.approve(id, authentication.getName());
    }

    @PatchMapping("/{id}/reject")
    public OwnerApplicationResponse reject(@PathVariable Long id,
                                           @Valid @RequestBody OwnerApplicationRejectRequest request,
                                           Authentication authentication) {
        return ownerApplicationService.reject(id, request.reason(), authentication.getName());
    }
}
