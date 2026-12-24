package com.sparta.springdeliverymini.exception;

// 배송 주소 형식 위반 (400). 주문을 만드는 경로가 늘어도 같은 규칙을 쓰도록 DTO가 아니라 DeliveryAddress에서 확인한다
public class InvalidAddressException extends RuntimeException {

    public InvalidAddressException(String message) {
        super(message);
    }
}
