package com.sparta.springdeliverymini.dto;

// 결제창에 그대로 넘기는 값. 금액과 주문번호는 서버가 정한다.
//
// tossOrderId: 공개 테스트 키는 여러 개발자가 함께 써서 주문 id만으로는 겹칠 수 있다. 그래서 난수를 붙인다.
// customerKey: 아이디나 이메일을 토스에 보내지 않도록 회원 id를 해시한다.
public record TossCheckoutResponse(String clientKey, String customerKey, String tossOrderId, long amount,
                                   String orderName) {
}
