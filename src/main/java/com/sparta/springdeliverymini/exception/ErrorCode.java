package com.sparta.springdeliverymini.exception;

// 클라이언트가 오류마다 다르게 대응할 때 쓰는 값. 문구는 바뀔 수 있으므로 분기는 code로만 한다.
// 화면 문구는 docs/api.md와 frontend/src/api/errorMessages.ts에 있다.
//
// 401 중 TOKEN_EXPIRED만 재발급하고 나머지는 다시 로그인해야 한다.
// REFRESH_TOKEN_REUSED는 이미 쓴 토큰이 다시 온 경우라 같은 로그인의 토큰을 모두 폐기한 상태다.
public enum ErrorCode {
    TOKEN_EXPIRED,
    TOKEN_INVALID,
    REFRESH_TOKEN_INVALID,
    REFRESH_TOKEN_EXPIRED,
    REFRESH_TOKEN_REVOKED,
    REFRESH_TOKEN_REUSED,

    // 400
    INVALID_ADDRESS,
    INVALID_DELIVERY_REQUEST, // 100자 초과나 제어 문자
    DUPLICATE_ORDER_ITEM, // 같은 메뉴는 수량으로 합쳐서 보내야 한다
    MIXED_STORE_ORDER,
    ORDER_AMOUNT_TOO_LARGE, // 총액이 long 범위를 넘음
    UNSUPPORTED_PAYMENT_METHOD, // 카드만 가능
    INVALID_IDEMPOTENCY_KEY,
    PAYMENT_AMOUNT_MISMATCH, // 토스 승인 금액이 주문 총액과 다름
    INVALID_PG_ORDER_ID, // 이 주문에 발급한 토스 주문번호가 아님
    PG_PAYMENT_REJECTED, // 카드 거절이나 결제 시간 만료. 결제창을 다시 연다
    INVALID_REFUND_AMOUNT, // 남은 결제 금액을 넘음
    INVALID_REJECT_REASON, // 고를 수 없는 사유이거나 기타인데 설명이 없음

    // 404
    ORDER_NOT_FOUND,
    MENU_NOT_FOUND, // 삭제된 메뉴도 포함
    PAYMENT_NOT_FOUND,

    // 409. 주문을 다시 불러와야 한다
    ORDER_ALREADY_PAID,
    ORDER_ALREADY_CANCELLED,
    ORDER_NOT_CANCELLABLE, // 주문수락 이후의 취소
    INVALID_ORDER_STATUS, // 그 밖의 주문 상태 규칙 위반
    PAYMENT_ALREADY_CANCELLED,
    PAYMENT_ALREADY_REFUNDED,
    PAYMENT_NOT_REFUNDABLE, // 배달 전 결제. 주문 취소를 써야 한다
    INVALID_PAYMENT_STATUS, // 그 밖의 결제 상태 규칙 위반
    PAYMENT_IN_PROGRESS, // 잠시 후 같은 키로 재시도

    // 422
    IDEMPOTENCY_KEY_REUSED, // 같은 키로 다른 요청을 보냄

    // 503. 같은 Idempotency-Key로 재시도한다
    PAYMENT_UNAVAILABLE, // Redis 장애
    PG_NOT_CONFIGURED, // 토스 키가 없거나 거부됨
    PG_RESULT_UNKNOWN, // 승인됐을 수 있으므로 결제창을 다시 열면 안 된다

    // 소셜 로그인
    SOCIAL_PROVIDER_NOT_SUPPORTED, // 404. 키가 없는 공급자도 포함
    SOCIAL_LINK_FORBIDDEN, // 403. 관리자 계정은 연결할 수 없다
    SOCIAL_ACCOUNT_ALREADY_LINKED, // 409. 다른 회원에 연결된 소셜 계정
    SOCIAL_PROVIDER_ALREADY_LINKED, // 409. 같은 공급자의 다른 계정이 이미 연결됨. 해제한 뒤 연결한다
    SOCIAL_LAST_LOGIN_METHOD, // 409. 해제하면 로그인할 방법이 없어진다
    // 콜백에서 ?error= 값으로만 쓴다
    OAUTH2_CANCELLED, // 동의 화면에서 취소
    OAUTH2_REQUEST_EXPIRED, // 시작 기록 쿠키가 없거나 만료됨
    SOCIAL_LINK_EXPIRED, // 연결 요청 쿠키가 없거나 만료됨
    OAUTH2_FAILED, // 그 밖의 실패

    // 비밀번호와 데모 계정
    INVALID_CURRENT_PASSWORD, // 400. 401이면 프론트가 토큰 만료로 보고 재발급한다
    PASSWORD_RESET_TOKEN_INVALID, // 400. 만료됐거나 이미 사용한 링크
    EMAIL_ALREADY_USED, // 409
    DEMO_ACCOUNT_PROTECTED, // 403. 방문자가 함께 쓰는 계정은 바꿀 수 없다
    DEMO_ADMIN_SCOPE, // 403. 데모 관리자는 데모 데이터만 다룬다
    DEMO_LOGIN_UNAVAILABLE, // 404
    DEMO_DATA_DISABLED, // 404
    DEMO_RESET_TOO_FREQUENT, // 429. 1분에 한 번만 가능
    PASSWORD_RESET_UNAVAILABLE, // 503. 메일 발송이 꺼져 있음

    // 이메일 인증
    EMAIL_VERIFICATION_TOKEN_INVALID, // 400. 만료됐거나 이미 사용한 링크
    EMAIL_VERIFICATION_TOO_FREQUENT, // 429
    EMAIL_VERIFICATION_UNAVAILABLE // 503. 메일 발송이 꺼져 있음
}
