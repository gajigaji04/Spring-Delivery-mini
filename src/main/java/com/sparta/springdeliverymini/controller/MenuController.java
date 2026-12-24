package com.sparta.springdeliverymini.controller;

import lombok.RequiredArgsConstructor;
import com.sparta.springdeliverymini.dto.MenuCreateRequest;
import com.sparta.springdeliverymini.dto.MenuResponse;
import com.sparta.springdeliverymini.dto.MenuUpdateRequest;
import com.sparta.springdeliverymini.dto.PageQuery;
import com.sparta.springdeliverymini.service.MenuService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class MenuController {

    private final MenuService menuService;

    @PostMapping("/menus")
    public ResponseEntity<MenuResponse> addMenu(
            @Valid @RequestBody MenuCreateRequest request,
            Authentication authentication) {
        MenuResponse menu = menuService.createMenu(
                request,
                authentication.getName()
        );

        return ResponseEntity.status(HttpStatus.CREATED).body(menu);
    }

    // 본문은 배열이고 페이지 정보는 응답 헤더로 준다
    @GetMapping("/menus")
    public ResponseEntity<List<MenuResponse>> getMenus(
            @RequestParam(defaultValue = PageQuery.DEFAULT_PAGE_PARAM) int page,
            @RequestParam(defaultValue = PageQuery.DEFAULT_SIZE_PARAM) int size) {
        return SliceResponse.of(menuService.getMenus(PageQuery.of(page, size)));
    }

    @GetMapping("/menus/{id}")
    public MenuResponse getMenu(@PathVariable Long id) {
        return menuService.getMenu(id);
    }

    @PutMapping("/menus/{id}")
    public ResponseEntity<MenuResponse> putMenu(
            @PathVariable Long id,
            @Valid @RequestBody MenuUpdateRequest request,
            Authentication authentication) {
        MenuResponse menu = menuService.putMenu(
                id,
                request,
                authentication.getName()
        );

        return ResponseEntity.status(HttpStatus.OK).body(menu);
    }

    // 기존 주문이 참조하므로 실제로 지우지 않고 deleted만 바꾼다
    @DeleteMapping("/menus/{id}")
    public ResponseEntity<Void> deleteMenu(
            @PathVariable Long id,
            Authentication authentication
    ) {
        menuService.deleteMenu(id, authentication.getName());

        return ResponseEntity.noContent().build();
    }
}
