package com.sparta.springdeliverymini.dto;

import com.sparta.springdeliverymini.entity.User;

// 관리자 응답에만 넣는다. 스케줄러가 처리했으면 null
public record SettlementActorResponse(Long id, String username) {

    public static SettlementActorResponse from(User user) {
        return user == null ? null : new SettlementActorResponse(user.getId(), user.getUsername());
    }
}
