package com.sparta.springdeliverymini.dto;

import com.sparta.springdeliverymini.entity.Store;

import java.time.LocalDateTime;

public record StoreResponse(
        Long id,
        String name,
        String description, // 없으면 null
        Long ownerId,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {

    public static StoreResponse from(Store store) {
        return new StoreResponse(
                store.getId(),
                store.getName(),
                store.getDescription(),
                store.getOwner().getId(), // 지연 로딩이어도 id는 추가 쿼리 없이 읽는다
                store.getCreatedAt(),
                store.getUpdatedAt()
        );
    }
}
