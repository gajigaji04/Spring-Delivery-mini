package com.sparta.springdeliverymini.entity;

import java.math.BigDecimal;
import java.math.RoundingMode;

// 결제 1건의 플랫폼 수수료. 자세한 규칙은 docs/money-policy.md.
//
// - 금액은 long, 수수료율 계산은 BigDecimal로 한다.
// - 수수료만 원 단위로 반올림(HALF_UP)하고 정산액은 결제액에서 수수료를 뺀다. 그래야 둘을 더하면 항상 결제액이 된다.
public record PaymentFee(BigDecimal rate, long feeAmount, long settlementAmount) {

    public static final RoundingMode ROUNDING_MODE = RoundingMode.HALF_UP;
    public static final int RATE_SCALE = 4;

    public static PaymentFee calculate(long amount, BigDecimal rate) {
        if (amount < 0) {
            throw new IllegalArgumentException("결제 금액은 0 이상이어야 합니다: " + amount);
        }
        validateRate(rate);

        // 수수료율이 1 이하라 결제액을 넘지 않는다
        long feeAmount = BigDecimal.valueOf(amount)
                .multiply(rate)
                .setScale(0, ROUNDING_MODE)
                .longValueExact();

        // DB에 저장되는 값(소수점 4자리)과 같게 맞춘다
        return new PaymentFee(rate.setScale(RATE_SCALE), feeAmount, amount - feeAmount);
    }

    // 부분 환불 1건의 수수료. 누적 환불액의 수수료에서 이전 누적 환불액의 수수료를 뺀다.
    // 환불마다 따로 반올림하면 1원 오차가 쌓여, 전부 환불했을 때 결제 수수료와 맞지 않는다.
    public static PaymentFee refundPortion(long paymentAmount, BigDecimal rate, long refundedBefore, long refundAmount) {
        if (refundAmount <= 0) {
            throw new IllegalArgumentException("환불 금액은 0보다 커야 합니다: " + refundAmount);
        }
        if (refundedBefore < 0 || refundAmount > paymentAmount - refundedBefore) {
            throw new IllegalArgumentException("환불 금액이 남은 결제 금액을 넘습니다: 결제 " + paymentAmount
                    + ", 이미 환불 " + refundedBefore + ", 요청 " + refundAmount);
        }
        long feeBefore = calculate(refundedBefore, rate).feeAmount();
        long feeAfter = calculate(refundedBefore + refundAmount, rate).feeAmount();
        long feeAmount = feeAfter - feeBefore;
        return new PaymentFee(rate.setScale(RATE_SCALE), feeAmount, refundAmount - feeAmount);
    }

    // 설정값을 읽을 때도 확인해 잘못된 수수료율이면 기동하지 않는다
    public static void validateRate(BigDecimal rate) {
        if (rate == null) {
            throw new IllegalArgumentException("수수료율을 지정해야 합니다.");
        }
        if (rate.signum() < 0 || rate.compareTo(BigDecimal.ONE) > 0) {
            throw new IllegalArgumentException("수수료율은 0 이상 1 이하여야 합니다: " + rate);
        }
        if (rate.stripTrailingZeros().scale() > RATE_SCALE) {
            throw new IllegalArgumentException("수수료율은 소수점 " + RATE_SCALE + "자리까지만 지정할 수 있습니다: " + rate);
        }
    }
}
