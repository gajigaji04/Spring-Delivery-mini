package com.sparta.springdeliverymini.service;

import com.sparta.springdeliverymini.dto.OrderCreateRequest;
import com.sparta.springdeliverymini.dto.OrderItemRequest;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.stream.Collectors;

// 같은 Idempotency-Key로 다른 주문이 왔는지 구분한다.
// 항목 순서나 앞뒤 공백처럼 저장 결과가 같은 차이는 무시한다. 주소 원문은 남기지 않는다
final class OrderRequestHash {

    private OrderRequestHash() {
    }

    static String of(OrderCreateRequest request) {
        String items = request.items().stream()
                .sorted(Comparator.comparing(OrderItemRequest::menuId).thenComparing(OrderItemRequest::quantity))
                .map(item -> item.menuId() + "x" + item.quantity())
                .collect(Collectors.joining(","));
        // 주소와 요청사항에는 줄바꿈을 쓸 수 없어 구분자로 안전하다
        return sha256(String.join("\n", items, text(request.zipCode()), text(request.roadAddress()),
                text(request.detailAddress()), text(request.deliveryRequest())));
    }

    private static String text(String value) {
        return value == null ? "" : value.strip();
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256을 사용할 수 없습니다.", e); // 모든 JVM에 있는 알고리즘이라 나지 않는다
        }
    }
}
