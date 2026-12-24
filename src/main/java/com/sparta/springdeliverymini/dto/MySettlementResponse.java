package com.sparta.springdeliverymini.dto;

import com.sparta.springdeliverymini.entity.Settlement;
import com.sparta.springdeliverymini.entity.SettlementStatus;

import java.time.LocalDate;
import java.time.LocalDateTime;

// 본인 매장 전체의 일 정산. 매장이 섞여 있어 매장 정보를 함께 준다.
// 관리자 응답의 처리자 정보는 사장님에게 주지 않는다
public record MySettlementResponse(
        Long id,
        Long storeId,
        String storeName,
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

    public static MySettlementResponse from(Settlement s) {
        return new MySettlementResponse(
                s.getId(), s.getStore().getId(), s.getStore().getName(), s.getSettlementDate(),
                s.getPaymentCount(), s.getTotalAmount(), s.getTotalFee(), s.getSalesSettlementAmount(),
                s.getRefundCount(), s.getRefundAmount(), s.getRefundFee(), s.getRefundSettlementAmount(),
                s.getCarriedInAmount(), s.getCarriedOutAmount(), s.getSettlementAmount(),
                s.getStatus(), s.getCreatedAt(), s.getConfirmedAt(), s.getPaidAt());
    }
}
