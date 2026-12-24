package com.sparta.deliverybackoffice.history;

import java.time.LocalDateTime;

// 필드 순서는 HistoryMapper.xml의 SELECT와 같아야 한다.
//
// targetId: 정산, 신청, 주문(환불), 매장(수수료율) 번호
// detail: 정산 날짜, 거절 사유, 환불 사유, 수수료율 변경 내용
// amount: 환불 금액. 다른 종류는 null
// actor: 처리한 관리자. V29 이전 환불이거나 체험 관리자에게 보일 수 없으면 null
public record HistoryItem(HistoryType type, String action, long targetId, String subject, String detail, Long amount,
                          String actor, LocalDateTime processedAt) {
}
