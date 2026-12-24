package com.sparta.springdeliverymini.entity;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import jakarta.persistence.*;

import java.time.LocalDateTime;

// 누가 언제 정산 상태를 바꿨는지 남기는 이력. 상태 변경과 같은 트랜잭션에서 저장하고 이후 바꾸지 않는다.
// 처리자는 인증된 관리자이고 스케줄러가 집계했으면 null이다.
// 시각은 정산의 확정, 지급 시각과 같아야 해서 Auditing을 쓰지 않는다.
@Entity
@Table(name = "settlement_status_histories",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_settlement_status_histories_settlement_to", columnNames = {"settlement_id", "to_status"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SettlementStatusHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "settlement_id", nullable = false, updatable = false)
    private Settlement settlement;

    // 집계로 처음 만들어졌으면 null
    @Enumerated(EnumType.STRING)
    @Column(length = 20, updatable = false)
    private SettlementStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20, updatable = false)
    private SettlementStatus toStatus;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "actor_user_id", updatable = false)
    private User actor;

    @Column(nullable = false, updatable = false)
    private LocalDateTime changedAt;

    private SettlementStatusHistory(Settlement settlement, SettlementStatus fromStatus, SettlementStatus toStatus,
                                    User actor, LocalDateTime changedAt) {
        if (settlement == null || changedAt == null) {
            throw new IllegalArgumentException("정산 이력에 필요한 값이 없습니다.");
        }
        // 상태를 바꾼 직후에 만들어야 한다
        if (settlement.getStatus() != toStatus) {
            throw new IllegalArgumentException(
                    "정산 상태와 이력이 맞지 않습니다. 정산: " + settlement.getStatus() + ", 이력: " + toStatus);
        }
        this.settlement = settlement;
        this.fromStatus = fromStatus;
        this.toStatus = toStatus;
        this.actor = actor;
        this.changedAt = changedAt;
    }

    // actor는 재집계한 관리자. 스케줄러면 null
    public static SettlementStatusHistory aggregated(Settlement settlement, User actor, LocalDateTime aggregatedAt) {
        return new SettlementStatusHistory(settlement, null, SettlementStatus.PENDING, actor, aggregatedAt);
    }

    public static SettlementStatusHistory confirmed(Settlement settlement, User admin) {
        requireActor(admin);
        return new SettlementStatusHistory(settlement, SettlementStatus.PENDING, SettlementStatus.CONFIRMED,
                admin, settlement.getConfirmedAt());
    }

    public static SettlementStatusHistory paid(Settlement settlement, User admin) {
        requireActor(admin);
        return new SettlementStatusHistory(settlement, SettlementStatus.CONFIRMED, SettlementStatus.PAID,
                admin, settlement.getPaidAt());
    }

    private static void requireActor(User actor) {
        if (actor == null) {
            throw new IllegalArgumentException("확정·지급 이력에는 처리자가 필요합니다.");
        }
    }
}
