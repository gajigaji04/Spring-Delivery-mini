package com.sparta.springdeliverymini.mail;

public record EmailMessage(String to, String subject, String text) {

    // 로그에 주소와 재설정 링크가 남지 않게 한다
    @Override
    public String toString() {
        return "EmailMessage[subject=" + subject + "]";
    }
}
