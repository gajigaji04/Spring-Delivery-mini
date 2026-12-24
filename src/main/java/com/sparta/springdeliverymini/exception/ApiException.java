package com.sparta.springdeliverymini.exception;

import lombok.Getter;
import org.springframework.http.HttpStatus;

@Getter
public class ApiException extends RuntimeException {

    private final HttpStatus status;

    // 같은 상태 코드 안에서 클라이언트의 대응이 달라질 때만 지정한다. 없으면 null
    private final ErrorCode code;

    public ApiException(HttpStatus status, String message) {
        this(status, null, message);
    }

    public ApiException(HttpStatus status, ErrorCode code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }
}
