package com.sparta.deliverybackoffice.history;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/backoffice/histories")
public class HistoryController {

    private final HistoryService service;

    public HistoryController(HistoryService service) {
        this.service = service;
    }

    // 최신순, 20건씩. type을 생략하면 전체
    @GetMapping
    public HistoryPage getHistories(@RequestParam(name = "type", required = false) HistoryType type,
                                    @RequestParam(name = "page", defaultValue = "0") int page,
                                    Authentication authentication) throws Exception {
        return service.getHistories(type, page, authentication.getName());
    }
}
