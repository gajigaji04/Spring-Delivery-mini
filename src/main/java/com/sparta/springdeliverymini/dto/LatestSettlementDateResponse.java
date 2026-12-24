package com.sparta.springdeliverymini.dto;

import java.time.LocalDate;

// 정산이 없으면 date는 null
public record LatestSettlementDateResponse(LocalDate date) {
}
