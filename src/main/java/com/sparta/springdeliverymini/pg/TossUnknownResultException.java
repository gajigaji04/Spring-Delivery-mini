package com.sparta.springdeliverymini.pg;

// 토스가 처리했는지 알 수 없는 경우. 시간 초과, 연결 끊김, 5xx 등이다.
// 실패로 보고 결제창을 다시 열면 두 번 결제될 수 있으므로, 조회하거나 같은 멱등 키로 다시 요청해야 한다
public class TossUnknownResultException extends RuntimeException {

    public TossUnknownResultException(String message) {
        super(message);
    }
}
