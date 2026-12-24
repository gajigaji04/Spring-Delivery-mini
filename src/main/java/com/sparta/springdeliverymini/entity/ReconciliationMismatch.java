package com.sparta.springdeliverymini.entity;

import com.sparta.springdeliverymini.exception.InvalidMismatchStatusException;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Objects;

// 대사에서 찾은 불일치 1건 (V33 토스, V34 정산)
// 결제·정산 기록은 자동으로 고치지 않음: 어느 쪽이 맞는지 서버가 단정할 수 없고, 잘못 고치면 근거까지 사라짐
// 원인이 해결돼 다음 대사에서 일치가 확인되면 RESOLVED (열린 불일치는 날짜와 관계없이 대사 때마다 다시 확인)
@Entity
@Table(name = "reconciliation_mismatches")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ReconciliationMismatch extends BaseEntity {

    private static final int MAX_NOTE_LENGTH = 500;

    // 대사 1회에서 찾은 불일치 내용
    public record Finding(ReconciliationMismatchType type, String referenceKey, Long orderId, Long storeId,
                          LocalDate settlementDate, Long internalAmount, Long comparedAmount, String detail) {
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "first_run_id", nullable = false, updatable = false)
    private ReconciliationRun firstRun;

    // 마지막으로 이 불일치를 다시 확인한(또는 해결을 확인한) 대사
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "last_run_id", nullable = false)
    private ReconciliationRun lastRun;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30, updatable = false)
    private ReconciliationMismatchType type;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ReconciliationMismatchStatus status;

    // 토스 결제 키, 정산 대사는 "매장 id:날짜"
    @Column(nullable = false, length = 200, updatable = false)
    private String referenceKey;

    @Column(updatable = false)
    private Long orderId;

    // 정산 대사만
    @Column(updatable = false)
    private Long storeId;

    @Column(updatable = false)
    private LocalDate settlementDate;

    // 비교한 금액 — AMOUNT_MISMATCH는 승인 금액, BALANCE_MISMATCH는 남은 금액, 정산 대사는 정산액. 그 쪽에 결제가 없으면 null
    private Long internalAmount;
    private Long comparedAmount;

    @Column(length = 500)
    private String detail;

    // 해결된 시각 (자동 해결 또는 관리자가 닫음)
    private LocalDateTime resolvedAt;

    // CLOSED일 때만 — 요청 값이 아니라 인증된 관리자
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "handled_by")
    private User handledBy;

    @Column(length = 500)
    private String handleNote;

    public ReconciliationMismatch(ReconciliationRun run, Finding finding) {
        this.firstRun = run;
        this.lastRun = run;
        this.type = finding.type();
        this.status = ReconciliationMismatchStatus.OPEN;
        this.referenceKey = finding.referenceKey();
        this.orderId = finding.orderId();
        this.storeId = finding.storeId();
        this.settlementDate = finding.settlementDate();
        this.internalAmount = finding.internalAmount();
        this.comparedAmount = finding.comparedAmount();
        this.detail = finding.detail();
    }

    public void seenAgain(ReconciliationRun run, Finding finding) {
        requireOpen();
        this.lastRun = run;
        this.internalAmount = finding.internalAmount();
        this.comparedAmount = finding.comparedAmount();
        this.detail = finding.detail();
    }

    // 금액·내용까지 같은 불일치인지 — 관리자가 닫은 것을 다시 열지 판단
    public boolean isSameAs(Finding finding) {
        return Objects.equals(internalAmount, finding.internalAmount())
                && Objects.equals(comparedAmount, finding.comparedAmount()) && Objects.equals(detail, finding.detail());
    }

    // 관리자가 확인하고 닫음 — 기록 자체를 고칠 수 없는 과거 차이(별도 송금 등으로 처리)의 근거를 남김
    public void close(User admin, String note, LocalDateTime now) {
        if (status != ReconciliationMismatchStatus.OPEN) {
            throw new InvalidMismatchStatusException("이미 처리된 불일치입니다. 현재 상태: " + status);
        }
        String trimmed = note == null ? "" : note.strip();
        if (admin == null || trimmed.isEmpty() || trimmed.length() > MAX_NOTE_LENGTH) {
            throw new IllegalArgumentException("불일치를 닫으려면 처리한 관리자와 처리 내용이 필요합니다.");
        }
        this.status = ReconciliationMismatchStatus.CLOSED;
        this.handledBy = admin;
        this.handleNote = trimmed;
        this.resolvedAt = now;
    }

    public void resolve(ReconciliationRun run, LocalDateTime now) {
        requireOpen();
        this.lastRun = run;
        this.status = ReconciliationMismatchStatus.RESOLVED;
        this.resolvedAt = now;
    }

    private void requireOpen() {
        if (status != ReconciliationMismatchStatus.OPEN) {
            throw new IllegalStateException("열린 불일치가 아닙니다: id=" + id + ", status=" + status);
        }
    }
}
