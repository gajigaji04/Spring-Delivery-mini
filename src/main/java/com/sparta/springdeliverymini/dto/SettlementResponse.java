package com.sparta.springdeliverymini.dto;

import com.sparta.springdeliverymini.entity.Settlement;
import com.sparta.springdeliverymini.entity.SettlementStatus;
import com.sparta.springdeliverymini.entity.SettlementStatusHistory;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

// 관리자가 보는 일 정산. 처리자는 상태 변경 이력에서 가져온다
public record SettlementResponse(
        Long id,
        Long storeId,
        String storeName,
        LocalDate settlementDate, // 배달완료 시각(Asia/Seoul)의 날짜
        int paymentCount,
        long totalAmount,
        long totalFee,
        long salesSettlementAmount, // totalAmount - totalFee
        int refundCount,
        long refundAmount,
        long refundFee, // 취소된 수수료
        long refundSettlementAmount,// 차감한 매장 정산액 합계
        long carriedInAmount, // 이전 정산에서 넘어온 금액
        long carriedOutAmount, // 다음 정산으로 넘긴 금액
        long settlementAmount, // 실제 지급액
        SettlementStatus status,
        LocalDateTime aggregatedAt, // 집계 시각
        LocalDateTime confirmedAt,
        LocalDateTime paidAt,
        SettlementActorResponse confirmedBy, // 확정 전이거나 V11 전에 확정됐으면 null
        SettlementActorResponse paidBy) { // 지급 전이거나 V11 전에 지급됐으면 null

    // histories에는 이 정산의 이력만 들어 있어야 한다
    public static SettlementResponse from(Settlement settlement, List<SettlementStatusHistory> histories) {
        return new SettlementResponse(
                settlement.getId(),
                settlement.getStore().getId(),
                settlement.getStore().getName(),
                settlement.getSettlementDate(),
                settlement.getPaymentCount(),
                settlement.getTotalAmount(),
                settlement.getTotalFee(),
                settlement.getSalesSettlementAmount(),
                settlement.getRefundCount(),
                settlement.getRefundAmount(),
                settlement.getRefundFee(),
                settlement.getRefundSettlementAmount(),
                settlement.getCarriedInAmount(),
                settlement.getCarriedOutAmount(),
                settlement.getSettlementAmount(),
                settlement.getStatus(),
                settlement.getCreatedAt(),
                settlement.getConfirmedAt(),
                settlement.getPaidAt(),
                actorOf(histories, SettlementStatus.CONFIRMED),
                actorOf(histories, SettlementStatus.PAID)
        );
    }

    private static SettlementActorResponse actorOf(List<SettlementStatusHistory> histories, SettlementStatus toStatus) {
        return histories.stream()
                .filter(history -> history.getToStatus() == toStatus)
                .findFirst()
                .map(history -> SettlementActorResponse.from(history.getActor()))
                .orElse(null);
    }
}
