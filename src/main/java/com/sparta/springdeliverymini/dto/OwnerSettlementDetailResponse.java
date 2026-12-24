package com.sparta.springdeliverymini.dto;

import com.sparta.springdeliverymini.entity.Settlement;
import com.sparta.springdeliverymini.entity.SettlementCarryover;
import com.sparta.springdeliverymini.entity.SettlementRefund;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

// 정산 1건이 어떤 판매, 환불, 이월로 이루어졌는지. 환불은 환불한 날이 아니라 이 정산에서 차감한 것을 보여 준다.
// carriedOut은 넘긴 이월분이 없으면 null
public record OwnerSettlementDetailResponse(
        Long storeId,
        String storeName,
        OwnerSettlementResponse settlement,
        List<SettlementItemResponse> sales,
        List<RefundDeduction> refundDeductions,
        List<CarriedIn> carriedIn,
        CarriedOut carriedOut) {

    // 금액은 차감할 때 저장한 값
    public record RefundDeduction(
            Long refundId, // 같은 결제에 부분 환불이 여러 건일 수 있다
            Long paymentId,
            Long orderId,
            long amount,
            long feeAmount,
            long settlementAmount,
            LocalDateTime deliveredAt,
            LocalDateTime refundedAt) {

        static RefundDeduction from(SettlementRefund r) {
            return new RefundDeduction(
                    r.getPaymentRefund().getId(),
                    r.getPayment().getId(),
                    r.getPayment().getOrder().getId(),
                    r.getAmount(),
                    r.getFeeAmount(),
                    r.getSettlementAmount(),
                    r.getPayment().getOrder().getDeliveredAt(),
                    r.getPaymentRefund().getRefundedAt());
        }
    }

    // 이월분을 넘긴 원래 정산
    public record CarriedIn(Long fromSettlementId, LocalDate fromSettlementDate, long amount) {

        static CarriedIn from(SettlementCarryover c) {
            return new CarriedIn(c.getFromSettlement().getId(), c.getFromSettlement().getSettlementDate(), c.getAmount());
        }
    }

    // deducted가 false면 아직 차감한 정산이 없다
    public record CarriedOut(long amount, boolean deducted, Long toSettlementId, LocalDate toSettlementDate) {
    }

    public static OwnerSettlementDetailResponse of(Settlement settlement,
                                                   List<SettlementItemResponse> sales,
                                                   List<SettlementRefund> refunds,
                                                   List<SettlementCarryover> carriedIn,
                                                   SettlementCarryover carriedOut) {
        CarriedOut out = null;
        if (settlement.getCarriedOutAmount() > 0) {
            out = carriedOut == null
                    ? new CarriedOut(settlement.getCarriedOutAmount(), false, null, null)
                    : new CarriedOut(carriedOut.getAmount(), true,
                    carriedOut.getToSettlement().getId(), carriedOut.getToSettlement().getSettlementDate());
        }
        return new OwnerSettlementDetailResponse(
                settlement.getStore().getId(),
                settlement.getStore().getName(),
                OwnerSettlementResponse.from(settlement),
                sales,
                refunds.stream().map(RefundDeduction::from).toList(),
                carriedIn.stream().map(CarriedIn::from).toList(),
                out);
    }
}
