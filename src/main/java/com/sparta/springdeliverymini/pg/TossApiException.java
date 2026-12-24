package com.sparta.springdeliverymini.pg;

// 토스가 요청을 명확히 거절한 경우 (4xx). tossMessage는 고객에게 보여 줘도 되는 문구다.
public class TossApiException extends RuntimeException {

    public static final String ALREADY_PROCESSED_PAYMENT = "ALREADY_PROCESSED_PAYMENT";
    public static final String ALREADY_CANCELED_PAYMENT = "ALREADY_CANCELED_PAYMENT";

    private final int httpStatus;
    private final String code;
    private final String tossMessage;

    public TossApiException(int httpStatus, String code, String tossMessage) {
        super("토스페이먼츠 요청 거절 status=" + httpStatus + ", code=" + code);
        this.httpStatus = httpStatus;
        this.code = code;
        this.tossMessage = tossMessage;
    }

    // 키 오류(0은 키 미설정)나 호출 한도 초과. 이 결제가 거절된 것이 아니라 요청 자체가 막힌 것이다.
    // 카드사 거절도 403으로 오므로 403은 넣지 않는다
    public boolean isBlocked() {
        return httpStatus == 0 || httpStatus == 401 || httpStatus == 429;
    }

    public int httpStatus() {
        return httpStatus;
    }

    public String code() {
        return code;
    }

    public String tossMessage() {
        return tossMessage;
    }
}
