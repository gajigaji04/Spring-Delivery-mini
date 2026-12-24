package com.sparta.springdeliverymini.pg;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;

// 토스 응답 중 이 서비스가 쓰는 값만 받는다. 카드 번호 같은 개인정보를 들고 있지 않기 위해서다
@JsonIgnoreProperties(ignoreUnknown = true)
public record TossPayment(String paymentKey, String orderId, String status, Long totalAmount, Long balanceAmount,
                          String method, String approvedAt) {

    public static final String DONE = "DONE";
    public static final String CANCELED = "CANCELED";
    public static final String PARTIAL_CANCELED = "PARTIAL_CANCELED";

    public boolean isDone() {
        return DONE.equals(status);
    }

    public boolean isCanceled() {
        return CANCELED.equals(status);
    }

    // 승인된 뒤 취소된 결제도 포함한다
    public boolean wasApproved() {
        return isDone() || isCanceled() || PARTIAL_CANCELED.equals(status);
    }

    // 잔액이 없는 응답이면 상태로 계산하고, 부분 취소처럼 알 수 없으면 예외
    public long remainingAmount() {
        if (balanceAmount != null) {
            return balanceAmount;
        }
        if (isCanceled()) {
            return 0;
        }
        if (isDone() && totalAmount != null) {
            return totalAmount;
        }
        throw new TossUnknownResultException("토스페이먼츠 결제의 남은 금액을 알 수 없음 status=" + status);
    }

    // 앞으로도 승인될 수 없어 결제창을 다시 열어야 한다
    public boolean isClosedWithoutApproval() {
        return "ABORTED".equals(status) || "EXPIRED".equals(status);
    }

    // DB 정밀도(마이크로초)에 맞춰 자른다. 값이 없거나 형식이 다르면 null
    public LocalDateTime approvedAtIn(ZoneId zone) {
        if (approvedAt == null || approvedAt.isBlank()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(approvedAt).atZoneSameInstant(zone).toLocalDateTime()
                    .truncatedTo(ChronoUnit.MICROS);
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
