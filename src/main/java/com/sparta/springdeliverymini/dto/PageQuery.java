package com.sparta.springdeliverymini.dto;

import com.sparta.springdeliverymini.exception.ApiException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;

// 한 번에 전체를 조회하지 못하도록 size에 상한을 둔다
public record PageQuery(int page, int size) {

    public static final int DEFAULT_SIZE = 20;
    public static final int MAX_SIZE = 100;

    // @RequestParam의 기본값에는 문자열 상수만 쓸 수 있다
    public static final String DEFAULT_PAGE_PARAM = "0";
    public static final String DEFAULT_SIZE_PARAM = "20";

    // 범위를 벗어난 값은 고쳐서 처리하지 않고 400으로 알려 준다
    public static PageQuery of(int page, int size) {
        if (page < 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "page: 0 이상이어야 합니다.");
        }
        if (size < 1 || size > MAX_SIZE) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "size: 1 이상 " + MAX_SIZE + " 이하여야 합니다.");
        }
        return new PageQuery(page, size);
    }

    // 정렬 기준이 고유해야 페이지 사이에 중복이나 누락이 없다
    public Pageable toPageable() {
        return PageRequest.of(page, size, Sort.by(Sort.Direction.ASC, "id"));
    }

    // 주문 목록처럼 정렬을 따로 정할 때
    public Pageable toPageable(Sort sort) {
        return PageRequest.of(page, size, sort);
    }
}
