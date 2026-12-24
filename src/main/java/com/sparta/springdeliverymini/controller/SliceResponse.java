package com.sparta.springdeliverymini.controller;

import org.springframework.data.domain.Slice;
import org.springframework.http.ResponseEntity;

import java.util.List;
import java.util.function.ToLongFunction;

// 본문은 배열로 두고 페이지 정보는 헤더로 준다. 배열을 읽던 클라이언트가 깨지지 않게 하기 위해서다.
// 목록을 볼 때마다 전체를 세지 않도록 개수는 주지 않고 다음 페이지가 있는지만 알린다
final class SliceResponse {

    static final String PAGE = "X-Page";
    static final String SIZE = "X-Size";
    static final String HAS_NEXT = "X-Has-Next";
    // 다음 페이지가 있을 때만 보낸다
    static final String NEXT_AFTER_ID = "X-Next-After-Id";

    private SliceResponse() {
    }

    static <T> ResponseEntity<List<T>> of(Slice<T> slice) {
        return ResponseEntity.ok()
                .header(PAGE, String.valueOf(slice.getNumber()))
                .header(SIZE, String.valueOf(slice.getSize()))
                .header(HAS_NEXT, String.valueOf(slice.hasNext()))
                .body(slice.getContent());
    }

    // 첫 페이지를 page로 받은 클라이언트도 이어서 afterId를 쓸 수 있게 한다
    static <T> ResponseEntity<List<T>> of(Slice<T> slice, ToLongFunction<T> idOf) {
        ResponseEntity.BodyBuilder builder = ResponseEntity.ok()
                .header(PAGE, String.valueOf(slice.getNumber()))
                .header(SIZE, String.valueOf(slice.getSize()))
                .header(HAS_NEXT, String.valueOf(slice.hasNext()));
        return withNextAfterId(builder, slice, idOf).body(slice.getContent());
    }

    // 페이지 번호가 없으므로 X-Page는 보내지 않는다
    static <T> ResponseEntity<List<T>> ofKeyset(Slice<T> slice, ToLongFunction<T> idOf) {
        ResponseEntity.BodyBuilder builder = ResponseEntity.ok()
                .header(SIZE, String.valueOf(slice.getSize()))
                .header(HAS_NEXT, String.valueOf(slice.hasNext()));
        return withNextAfterId(builder, slice, idOf).body(slice.getContent());
    }

    private static <T> ResponseEntity.BodyBuilder withNextAfterId(
            ResponseEntity.BodyBuilder builder, Slice<T> slice, ToLongFunction<T> idOf) {
        if (slice.hasNext()) {
            List<T> content = slice.getContent();
            builder.header(NEXT_AFTER_ID, String.valueOf(idOf.applyAsLong(content.get(content.size() - 1))));
        }
        return builder;
    }
}
