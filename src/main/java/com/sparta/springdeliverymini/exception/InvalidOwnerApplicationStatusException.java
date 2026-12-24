package com.sparta.springdeliverymini.exception;

// 이미 처리된 신청을 다시 승인하거나, 고객이 아닌 회원을 사장님으로 전환하는 경우 (409)
public class InvalidOwnerApplicationStatusException extends RuntimeException {

    public InvalidOwnerApplicationStatusException(String message) {
        super(message);
    }
}
