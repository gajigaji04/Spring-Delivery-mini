package com.sparta.deliverybackoffice.history;

public enum HistoryType {
    SETTLEMENT, // 재집계, 확정, 지급. 스케줄러의 집계는 뺀다
    OWNER_APPLICATION,  // 사장님 전환 신청 승인·거절
    REFUND, // V29 이전 환불은 처리한 관리자를 알 수 없다
    FEE_RATE // V29부터 기록된다
}
