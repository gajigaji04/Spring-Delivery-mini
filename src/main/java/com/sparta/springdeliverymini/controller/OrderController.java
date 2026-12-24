package com.sparta.springdeliverymini.controller;

import lombok.RequiredArgsConstructor;
import com.sparta.springdeliverymini.dto.KeysetQuery;
import com.sparta.springdeliverymini.dto.OrderCreateRequest;
import com.sparta.springdeliverymini.dto.OrderDetailResponse;
import com.sparta.springdeliverymini.dto.OrderRejectReasonResponse;
import com.sparta.springdeliverymini.dto.OrderRejectRequest;
import com.sparta.springdeliverymini.dto.OrderResponse;
import com.sparta.springdeliverymini.dto.OrderStatusUpdateRequest;
import com.sparta.springdeliverymini.dto.PageQuery;
import com.sparta.springdeliverymini.exception.ApiException;
import com.sparta.springdeliverymini.service.OrderService;
import com.sparta.springdeliverymini.service.OrderService.CreatedOrder;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class OrderController {

    private final OrderService orderService;

    // 같은 Idempotency-Key로 다시 보내면 이미 만든 주문을 돌려준다. 키가 없으면 매번 새 주문
    @PostMapping("/orders")
    public ResponseEntity<OrderResponse> createOrder(
            @Valid @RequestBody OrderCreateRequest request,
            @RequestHeader(name = PaymentController.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            Authentication authentication) {
        CreatedOrder created = orderService.createOrder(request, authentication.getName(), idempotencyKey);

        ResponseEntity.BodyBuilder response = ResponseEntity.status(HttpStatus.CREATED);
        if (created.replayed()) {
            response.header(PaymentController.REPLAYED_HEADER, "true");
        }
        return response.body(created.order());
    }

    // 본문은 배열이고 페이지 정보는 응답 헤더로 준다.
    // afterId를 주면 그 주문 다음부터 조회한다. page와 함께 주면 어느 쪽 기준인지 알 수 없어 400
    @GetMapping("/orders")
    public ResponseEntity<List<OrderResponse>> getOrders(
            @RequestParam(required = false) Integer page,
            @RequestParam(defaultValue = PageQuery.DEFAULT_SIZE_PARAM) int size,
            @RequestParam(required = false) Long afterId,
            Authentication authentication
    ) {
        if (afterId != null) {
            if (page != null) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "page와 afterId는 함께 사용할 수 없습니다.");
            }
            return SliceResponse.ofKeyset(
                    orderService.getOrdersAfter(authentication.getName(), KeysetQuery.of(afterId, size)),
                    OrderResponse::id);
        }
        int pageNumber = page == null ? Integer.parseInt(PageQuery.DEFAULT_PAGE_PARAM) : page;
        return SliceResponse.of(
                orderService.getOrders(authentication.getName(), PageQuery.of(pageNumber, size)),
                OrderResponse::id);
    }

    @GetMapping("/orders/{id}")
    public OrderDetailResponse getOrder(@PathVariable Long id, Authentication authentication) {
        return orderService.getOrder(id, authentication.getName());
    }

    @PatchMapping("/orders/{id}/cancel")
    public ResponseEntity<Void> cancelOrder(
            @PathVariable Long id,
            Authentication authentication
    ) {
        orderService.cancelOrder(id, authentication.getName());

        return ResponseEntity.noContent().build();
    }

    @GetMapping("/order-reject-reasons")
    public List<OrderRejectReasonResponse> getRejectReasons() {
        return orderService.getRejectReasons();
    }

    // 수락 대기 주문만 거절할 수 있고 결제는 전액 취소된다
    @PatchMapping("/orders/{id}/reject")
    public ResponseEntity<Void> rejectOrder(
            @PathVariable Long id,
            @Valid @RequestBody OrderRejectRequest request,
            Authentication authentication
    ) {
        orderService.rejectOrder(id, authentication.getName(), request.reasonCode(), request.detail());
        return ResponseEntity.noContent().build();
    }

    // 수락, 조리 시작, 배달 시작, 배달 완료. 순서는 Order가 확인한다
    @PatchMapping("/orders/{id}/status")
    public ResponseEntity<Void> statusOrder(
            @PathVariable Long id,
            @Valid @RequestBody OrderStatusUpdateRequest request,
            Authentication authentication
    ) {
        orderService.statusOrder(
                id,
                authentication.getName(),
                request.status()
        );

        return ResponseEntity.noContent().build();
    }
}
