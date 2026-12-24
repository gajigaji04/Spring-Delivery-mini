package com.sparta.springdeliverymini.entity;

import com.sparta.springdeliverymini.exception.InvalidOwnerApplicationStatusException;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

// 사장님 전환 신청. 신청만 승인되고 역할이 그대로인 일이 없도록 승인과 역할 변경을 같은 메서드에서 한다
@Entity
@Table(name = "owner_applications")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class OwnerApplication extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false, updatable = false)
    private User user;

    // 관리자가 승인할지 판단하는 근거
    @Column(nullable = false, length = 50, updatable = false)
    private String businessName;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OwnerApplicationStatus status;

    @Column(length = 255)
    private String rejectReason;

    @Column(nullable = false, updatable = false)
    private LocalDateTime requestedAt;

    private LocalDateTime decidedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "decided_by")
    private User decidedBy;

    public OwnerApplication(User user, String businessName, LocalDateTime requestedAt) {
        if (user == null || businessName == null || businessName.isBlank() || requestedAt == null) {
            throw new IllegalArgumentException("사장님 전환 신청에 필요한 값이 없습니다.");
        }
        this.user = user;
        this.businessName = businessName.strip();
        this.status = OwnerApplicationStatus.REQUESTED;
        this.requestedAt = requestedAt;
    }

    public void approve(User admin, LocalDateTime now) {
        requireRequested("승인");
        requireDecider(admin, now);
        user.promoteToOwner();
        this.status = OwnerApplicationStatus.APPROVED;
        this.decidedBy = admin;
        this.decidedAt = now;
    }

    // 사유는 신청자에게 그대로 보인다
    public void reject(User admin, String reason, LocalDateTime now) {
        requireRequested("거절");
        requireDecider(admin, now);
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("거절 사유가 필요합니다.");
        }
        this.status = OwnerApplicationStatus.REJECTED;
        this.rejectReason = reason.strip();
        this.decidedBy = admin;
        this.decidedAt = now;
    }

    private void requireRequested(String action) {
        if (status != OwnerApplicationStatus.REQUESTED) {
            throw new InvalidOwnerApplicationStatusException(
                    "승인 대기 중인 신청만 " + action + "할 수 있습니다. 현재 상태: " + status);
        }
    }

    private static void requireDecider(User admin, LocalDateTime now) {
        // DB CHECK도 막지만 원인을 바로 알 수 있게 먼저 확인한다
        if (admin == null || now == null) {
            throw new IllegalArgumentException("처리자와 처리 시각이 필요합니다.");
        }
    }
}
