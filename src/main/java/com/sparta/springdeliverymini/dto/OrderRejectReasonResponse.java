package com.sparta.springdeliverymini.dto;

// 사장님이 고를 수 있는 거절 사유 하나 (공통코드 ORDER_REJECT_REASON 중 사용 중인 것)
public record OrderRejectReasonResponse(
        String code,
        String name,
        boolean detailRequired) { // true면 설명 없이 거절할 수 없음
}
