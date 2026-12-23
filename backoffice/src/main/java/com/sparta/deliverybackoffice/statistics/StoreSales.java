package com.sparta.deliverybackoffice.statistics;

// 필드 순서 = StatisticsMapper.xml의 SELECT 컬럼 순서
public record StoreSales(long storeId, String storeName, long paymentCount, long salesAmount) {
}
