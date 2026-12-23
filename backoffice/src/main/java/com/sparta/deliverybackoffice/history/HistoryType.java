package com.sparta.deliverybackoffice.history;

public enum HistoryType {
    SETTLEMENT,         // 관리자가 한 정산 재집계·확정·지급 (스케줄러의 매일 집계는 제외)
    OWNER_APPLICATION,  // 사장님 전환 신청 승인·거절
    REFUND,             // 환불 — V29 이전 환불은 처리한 관리자 기록이 없음
    FEE_RATE            // 매장 수수료율 변경 (V29부터 기록)
}
