package com.sparta.springdeliverymini.lock;

// 락을 잡았는지 알 수 없으므로 작업을 실행하면 안 된다. 작업 안에서 난 DB 오류와 구분하려고 따로 만들었다
public class LockUnavailableException extends RuntimeException {

    public LockUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
