package com.sparta.springdeliverymini.exception;

// 확정하지 않은 정산을 지급하거나, 이미 지급한 정산을 다시 지급하는 경우 (409)
public class InvalidSettlementStatusException extends RuntimeException {

    public InvalidSettlementStatusException(String message) {
        super(message);
    }
}
