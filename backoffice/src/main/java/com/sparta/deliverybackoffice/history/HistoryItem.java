package com.sparta.deliverybackoffice.history;

import java.time.LocalDateTime;

// 필드 순서 = HistoryMapper.xml의 SELECT 컬럼 순서
// action   : PENDING(재집계)·CONFIRMED·PAID / APPROVED·REJECTED / REFUNDED / FEE_RATE_CHANGED
// targetId : 정산 번호 / 신청 번호 / 주문 번호(환불) / 매장 번호(수수료율)
// detail   : 정산 날짜 / 거절 사유 / 환불 사유 / 이전 → 새 수수료율, amount는 환불 금액 (다른 종류는 null)
// actor    : 처리한 관리자. 기록이 없거나(V29 이전 환불), 체험 관리자에게 보일 수 없는 아이디면 null
public record HistoryItem(HistoryType type, String action, long targetId, String subject, String detail, Long amount,
                          String actor, LocalDateTime processedAt) {
}
