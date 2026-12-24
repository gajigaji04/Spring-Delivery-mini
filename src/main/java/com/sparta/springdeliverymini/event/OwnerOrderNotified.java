package com.sparta.springdeliverymini.event;

import com.sparta.springdeliverymini.dto.OwnerOrderEventResponse;

// 사장님 알림을 저장했다는 이벤트. 커밋된 뒤 OwnerOrderStreamRegistry가 화면으로 보낸다.
// ownerId는 이벤트가 생긴 시점의 매장 주인이다
public record OwnerOrderNotified(Long ownerId, OwnerOrderEventResponse payload) {
}
