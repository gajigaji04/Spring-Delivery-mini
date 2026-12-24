package com.sparta.springdeliverymini.entity;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import jakarta.persistence.*;

import java.time.LocalDateTime;
import java.util.UUID;

// 처리한 이벤트의 기록. 같은 이벤트를 두 번 처리하지 않게 한다.
// JPA로 저장하다 PK 위반이 나면 트랜잭션 전체가 중단되므로 저장은 insertIfAbsent로만 한다
@Entity
@Table(name = "consumed_events")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ConsumedEvent {

    @Id
    private UUID eventId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 50)
    private OutboxEventType eventType;

    @Column(nullable = false)
    private LocalDateTime consumedAt;
}
