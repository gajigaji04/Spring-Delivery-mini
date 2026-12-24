package com.sparta.springdeliverymini.entity;

import com.sparta.springdeliverymini.exception.InvalidMismatchStatusException;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Objects;

// 대사에서 찾은 불일치 1건. 어느 쪽이 맞는지 서버가 단정할 수 없어 결제나 정산 기록을 자동으로 고치지 않는다.
@Entity
@Table(name = "reconciliation_mismatches")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ReconciliationMismatch extends BaseEntity {

    private static final int MAX_NOTE_LENGTH = 500;

    public record Finding(ReconciliationMismatchType type, String referenceKey, Long orderId, Long storeId,
                          LocalDate settlementDate, Long internalAmount, Long comparedAmount, String detail) {
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "first_run_id", nullable = false, updatable = false)
    private ReconciliationRun firstRun;

    // 마지막으로 이 불일치를 확인한 대사
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "last_run_id", nullable = false)
    private ReconciliationRun lastRun;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30, updatable = false)
    private ReconciliationMismatchType type;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ReconciliationMismatchStatus status;

    // 토스 결제 키. 정산 대사는 "매장 id:날짜"
    @Column(nullable = false, length = 200, updatable = false)
    private String referenceKey;

    @Column(updatable = false)
    private Long orderId;

    // 정산 대사에만 있다
    @Column(updatable = false)
    private Long storeId;

    @Column(updatable = false)
    private LocalDate settlementDate;

    // 승인 금액, 남은 금액, 정산액 중 불일치 종류에 맞는 값. 그쪽에 결제가 없으면 null
    private Long internalAmount;
    private Long comparedAmount;

    @Column(length = 500)
    private String detail;

    // 자동으로 해결됐거나 관리자가 닫은 시각
    private LocalDateTime resolvedAt;

    // CLOSED일 때만 있다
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

    // 관리자가 닫은 것을 다시 열지 판단할 때 쓴다
    public boolean isSameAs(Finding finding) {
        return Objects.equals(internalAmount, finding.internalAmount())
                && Objects.equals(comparedAmount, finding.comparedAmount()) && Objects.equals(detail, finding.detail());
    }

    // 별도 송금처럼 기록을 고치지 않고 처리한 차이의 근거를 남긴다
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
