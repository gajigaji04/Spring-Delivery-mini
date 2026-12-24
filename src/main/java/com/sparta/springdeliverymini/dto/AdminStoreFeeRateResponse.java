package com.sparta.springdeliverymini.dto;

import com.sparta.springdeliverymini.entity.Store;

import java.math.BigDecimal;

// 수수료율은 내부 정보라 누구나 보는 StoreResponse에는 넣지 않는다
public record AdminStoreFeeRateResponse(
        Long storeId,
        String storeName,
        BigDecimal feeRate, // 설정하지 않았으면 null
        BigDecimal effectiveFeeRate, // 다음 결제에 적용되는 수수료율
        boolean defaultFeeRateApplied // 공통 수수료율을 쓰고 있으면 true
) {

    public static AdminStoreFeeRateResponse of(Store store, BigDecimal defaultRate) {
        return new AdminStoreFeeRateResponse(
                store.getId(),
                store.getName(),
                store.getFeeRate(),
                store.effectiveFeeRate(defaultRate),
                store.getFeeRate() == null
        );
    }
}
