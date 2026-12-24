package com.sparta.deliverybackoffice.search;

import java.time.LocalDateTime;
import java.util.List;

// 이메일, 주소, 요청사항은 넣지 않는다. 이 모듈의 DB 계정은 읽을 권한도 없다.
// 안쪽 record의 필드 순서는 SearchMapper.xml의 SELECT와 같아야 한다
public record SearchResult(Section<Member> members, Section<StoreItem> stores, Section<OrderItem> orders) {

    // hasMore면 검색어를 좁히라고 안내한다
    public record Section<T>(List<T> items, boolean hasMore) {

        // rows는 한도보다 1건 더 읽은 결과
        static <T> Section<T> of(List<T> rows, int limit) {
            return new Section<>(rows.subList(0, Math.min(rows.size(), limit)), rows.size() > limit);
        }
    }

    public record Member(long id, String username, String role, LocalDateTime createdAt) {
    }

    // 체험 관리자는 데모 사장님의 매장만 보므로 ownerUsername은 가리지 않는다
    public record StoreItem(long id, String name, String ownerUsername, LocalDateTime createdAt) {
    }

    // customerUsername: 체험 관리자에게는 데모 회원이 아니면 null
    // paymentStatus: 결제하지 않은 주문이면 null
    public record OrderItem(long id, String customerUsername, String storeName, long totalPrice, String status,
                            String paymentStatus, LocalDateTime createdAt) {
    }
}
