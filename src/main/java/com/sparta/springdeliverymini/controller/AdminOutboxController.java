package com.sparta.springdeliverymini.controller;

import com.sparta.springdeliverymini.dto.OutboxEventResponse;
import com.sparta.springdeliverymini.dto.OutboxRepublishResponse;
import com.sparta.springdeliverymini.dto.PageQuery;
import com.sparta.springdeliverymini.entity.OutboxEventStatus;
import com.sparta.springdeliverymini.service.AdminOutboxService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/admin/outbox-events")
@RequiredArgsConstructor
public class AdminOutboxController {

    private final AdminOutboxService adminOutboxService;

    // 기본은 운영자가 확인할 FAILED
    @GetMapping
    public ResponseEntity<List<OutboxEventResponse>> getEvents(
            @RequestParam(defaultValue = "FAILED") OutboxEventStatus status,
            @RequestParam(defaultValue = PageQuery.DEFAULT_PAGE_PARAM) int page,
            @RequestParam(defaultValue = PageQuery.DEFAULT_SIZE_PARAM) int size,
            Authentication authentication) {
        return SliceResponse.of(
                adminOutboxService.getEvents(status, PageQuery.of(page, size), authentication.getName()));
    }

    // FAILED가 아니면 409. 실제 발행은 다음 발행 주기에 한다
    @PostMapping("/{id}/republish")
    public OutboxEventResponse republish(@PathVariable Long id, Authentication authentication) {
        return adminOutboxService.republish(id, authentication.getName());
    }

    @PostMapping("/republish")
    public OutboxRepublishResponse republishFailed(
            @RequestParam(defaultValue = "100") int limit, Authentication authentication) {
        return adminOutboxService.republishFailed(limit, authentication.getName());
    }
}
