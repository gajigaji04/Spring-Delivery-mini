package com.sparta.springdeliverymini.dto;

import com.sparta.springdeliverymini.exception.ApiException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;

// afterId 주문 다음부터 size건. 0이면 처음부터 조회한다.
// OFFSET은 뒤쪽 페이지일수록 많은 행을 읽고 버리지만 keyset은 바로 이어서 읽는다. 조회 중에 새 주문이 들어와도 중복이 없다
public record KeysetQuery(long afterId, int size) {

    // 범위는 PageQuery와 같다
    public static KeysetQuery of(long afterId, int size) {
        if (afterId < 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "afterId: 0 이상이어야 합니다.");
        }
        if (size < 1 || size > PageQuery.MAX_SIZE) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "size: 1 이상 " + PageQuery.MAX_SIZE + " 이하여야 합니다.");
        }
        return new KeysetQuery(afterId, size);
    }

    public boolean fromStart() {
        return afterId == 0;
    }

    // 위치는 afterId가 정하므로 OFFSET은 항상 0이다
    public Pageable toPageable(Sort sort) {
        return PageRequest.of(0, size, sort);
    }
}
