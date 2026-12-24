package com.sparta.springdeliverymini.dto;

import com.sparta.springdeliverymini.entity.Settlement;
import com.sparta.springdeliverymini.entity.SettlementStatus;

import java.time.LocalDate;
import java.time.LocalDateTime;

// 사장님이 보는 일 정산. 관리자 전용 필드가 생겨도 노출되지 않도록 관리자 응답과 나눴다
public record OwnerSettlementResponse(
        Long id,
        LocalDate settlementDate, // 배달완료 시각(Asia/Seoul)의 날짜
        int paymentCount,
        long totalAmount,
        long totalFee,
        long salesSettlementAmount,
        int refundCount,
        long refundAmount,
        long refundFee,
        long refundSettlementAmount,// 이 정산에서 차감한 매장 정산액 합계
        long carriedInAmount, // 이전 정산에서 넘어온 금액
        long carriedOutAmount, // 다음 정산으로 넘긴 금액
        long settlementAmount, // 실제 지급액
        SettlementStatus status,
        LocalDateTime aggregatedAt,
        LocalDateTime confirmedAt,  // PENDING이면 null
        LocalDateTime paidAt) {     // PAID가 아니면 null

    public static OwnerSettlementResponse from(Settlement s) {
        return new OwnerSettlementResponse(
                s.getId(), s.getSettlementDate(),
                s.getPaymentCount(), s.getTotalAmount(), s.getTotalFee(), s.getSalesSettlementAmount(),
                s.getRefundCount(), s.getRefundAmount(), s.getRefundFee(), s.getRefundSettlementAmount(),
                s.getCarriedInAmount(), s.getCarriedOutAmount(), s.getSettlementAmount(),
                s.getStatus(), s.getCreatedAt(), s.getConfirmedAt(), s.getPaidAt());
    }
}
