package com.sparta.springdeliverymini.controller;

import com.sparta.springdeliverymini.config.OwnerStreamProperties;
import com.sparta.springdeliverymini.event.OwnerOrderStreamRegistry;
import com.sparta.springdeliverymini.service.OwnerOrderStreamService;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequiredArgsConstructor
public class OwnerOrderStreamController {

    private final OwnerOrderStreamService ownerOrderStreamService;
    private final OwnerOrderStreamRegistry registry;
    private final OwnerStreamProperties properties;

    // storeId가 없으면 본인의 모든 매장.
    // 연결은 owner-stream.timeout이 지나면 서버가 닫고, 클라이언트가 새 토큰으로 다시 연결한다
    @GetMapping(value = "/api/owner/order-events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter subscribe(@RequestParam(required = false) Long storeId, Authentication authentication,
                                HttpServletResponse response) {
        Long userId = ownerOrderStreamService.authorize(authentication.getName(), storeId);
        // 프록시가 응답을 모아 두지 않고 바로 보내게 한다
        response.setHeader("X-Accel-Buffering", "no");
        response.setHeader("Cache-Control", "no-store");
        return registry.register(userId, storeId, new SseEmitter(properties.timeout().toMillis()));
    }
}
