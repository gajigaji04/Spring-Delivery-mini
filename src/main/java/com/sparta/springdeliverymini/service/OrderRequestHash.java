package com.sparta.springdeliverymini.service;

import com.sparta.springdeliverymini.dto.OrderCreateRequest;
import com.sparta.springdeliverymini.dto.OrderItemRequest;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.stream.Collectors;

// 주문 요청 내용의 해시 (V28) — 같은 Idempotency-Key에 다른 주문이 왔는지 구분
// 서버가 같은 주문으로 저장할 요청은 같은 값: 항목 순서, 주소·요청사항의 앞뒤 공백, 빈 값과 null의 차이는 무시
// 주소 원문은 남기지 않고 해시만 저장
final class OrderRequestHash {

    private OrderRequestHash() {
    }

    static String of(OrderCreateRequest request) {
        String items = request.items().stream()
                .sorted(Comparator.comparing(OrderItemRequest::menuId).thenComparing(OrderItemRequest::quantity))
                .map(item -> item.menuId() + "x" + item.quantity())
                .collect(Collectors.joining(","));
        // 줄바꿈은 주소·요청사항에 쓸 수 없는 문자라 구분자로 안전함 (DeliveryAddress·Order가 거절)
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
            throw new IllegalStateException("SHA-256을 사용할 수 없습니다.", e); // 모든 JVM에 포함된 알고리즘이라 발생하지 않음
        }
    }
}
