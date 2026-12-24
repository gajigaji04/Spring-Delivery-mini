package com.sparta.springdeliverymini.pg;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;

// 토스 거래 1건 (거래 조회 API, V33) — 승인 1번, 취소 1번이 각각 거래. 쓰는 값만 받음
//
// 토스 문서에 취소 거래의 금액 부호와 상태 표기가 적혀 있지 않음(2026-12-24 확인)
// → 금액은 절댓값으로 보고, 이 목록만으로 불일치를 확정하지 않음 (service.ReconciliationService가 결제 조회로 확정)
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

    // 필요한 값이 없으면 어느 날짜·결제의 거래인지 알 수 없음 → 빼고 비교하지 않고 대사 자체를 실패로 처리
    public LocalDateTime transactionAtIn(ZoneId zone) {
        try {
            return OffsetDateTime.parse(transactionAt).atZoneSameInstant(zone).toLocalDateTime();
        } catch (DateTimeParseException | NullPointerException e) {
            throw new TossUnknownResultException("토스페이먼츠 거래 시각을 해석할 수 없음");
        }
    }
}
