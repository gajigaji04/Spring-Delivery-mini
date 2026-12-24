package com.sparta.springdeliverymini.pg;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;

// 토스 거래 1건. 승인과 취소가 각각 한 건이다.
// 취소 거래의 금액 부호와 상태 표기가 토스 문서에 없어(2026-12-24 확인) 금액은 절댓값으로 본다.
@JsonIgnoreProperties(ignoreUnknown = true)
public record TossTransaction(String transactionKey, String paymentKey, String orderId, String status,
                              String transactionAt, Long amount) {

    public boolean isApproval() {
        return TossPayment.DONE.equals(status);
    }

    public boolean isCancel() {
        return TossPayment.CANCELED.equals(status) || TossPayment.PARTIAL_CANCELED.equals(status);
    }

    public long absoluteAmount() {
        return amount == null ? 0 : Math.abs(amount);
    }

    // 어느 날짜의 거래인지 알 수 없으면 빼고 비교하지 않고 대사를 실패로 끝낸다
    public LocalDateTime transactionAtIn(ZoneId zone) {
        try {
            return OffsetDateTime.parse(transactionAt).atZoneSameInstant(zone).toLocalDateTime();
        } catch (DateTimeParseException | NullPointerException e) {
            throw new TossUnknownResultException("토스페이먼츠 거래 시각을 해석할 수 없음");
        }
    }
}
