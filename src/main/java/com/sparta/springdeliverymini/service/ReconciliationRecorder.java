package com.sparta.springdeliverymini.service;

import com.sparta.springdeliverymini.entity.ReconciliationKind;
import com.sparta.springdeliverymini.entity.ReconciliationMismatch;
import com.sparta.springdeliverymini.entity.ReconciliationMismatchStatus;
import com.sparta.springdeliverymini.entity.ReconciliationMismatchType;
import com.sparta.springdeliverymini.entity.ReconciliationRun;
import com.sparta.springdeliverymini.entity.ReconciliationRunStatus;
import com.sparta.springdeliverymini.repository.ReconciliationMismatchRepository;
import com.sparta.springdeliverymini.repository.ReconciliationRunRepository;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

// 대사 결과 저장 — 토스 대사·정산 대사 공통 (V34)
// - 열린 불일치가 이미 있으면 갱신, 일치하게 됐으면 RESOLVED, 처음 보면 새로 기록
// - 관리자가 닫은(CLOSED) 것과 내용이 같으면 다시 열지 않음 → 고칠 수 없는 과거 차이로 알림이 계속 울리지 않도록
@Slf4j
@Component
public class ReconciliationRecorder {

    private final ReconciliationRunRepository runRepository;
    private final ReconciliationMismatchRepository mismatchRepository;
    private final Clock clock;
    private final TransactionTemplate transaction;

    public ReconciliationRecorder(ReconciliationRunRepository runRepository,
                                  ReconciliationMismatchRepository mismatchRepository, Clock clock,
                                  MeterRegistry meterRegistry, PlatformTransactionManager transactionManager) {
        this.runRepository = runRepository;
        this.mismatchRepository = mismatchRepository;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactionManager);
        for (ReconciliationMismatchType type : ReconciliationMismatchType.values()) {
            Gauge.builder("reconciliation.mismatches.open", mismatchRepository,
                            r -> r.countByStatusAndType(ReconciliationMismatchStatus.OPEN, type))
                    .tag("type", type.name().toLowerCase())
                    .description("해결되지 않은 대사 불일치 수")
                    .register(meterRegistry);
        }
    }

    // judged: 판정이 끝난 키 → 발견한 불일치 (빈 목록이면 일치). 판정을 미룬 키는 넣지 않음 → 열린 불일치를 그대로 둠
    record Result(int checked, int inProgress, int ignored, ReconciliationRun.Totals totals,
                  Map<String, List<ReconciliationMismatch.Finding>> judged) {
    }

    Set<String> openKeys(ReconciliationKind kind) {
        Set<String> keys = new HashSet<>();
        mismatchRepository.findAllByStatusAndTypeIn(ReconciliationMismatchStatus.OPEN, ReconciliationMismatchType.of(kind))
                .forEach(m -> keys.add(m.getReferenceKey()));
        return keys;
    }

    ReconciliationRun complete(ReconciliationKind kind, LocalDate date, LocalDateTime startedAt, Result result) {
        ReconciliationRun run = transaction.execute(status -> save(kind, date, startedAt, result));
        if (run.getMismatchCount() > 0) {
            log.error("대사 불일치 있음 kind={}, date={}, checked={}, mismatched={}", kind, date, run.getCheckedCount(),
                    run.getMismatchCount());
        } else {
            log.info("대사 완료 kind={}, date={}, checked={}, inProgress={}", kind, date, run.getCheckedCount(),
                    run.getInProgressCount());
        }
        return run;
    }

    ReconciliationRun fail(ReconciliationKind kind, LocalDate date, LocalDateTime startedAt, RuntimeException e) {
        log.error("대사 실패 — 판정하지 않음 kind={}, date={}", kind, date, e);
        return transaction.execute(status -> runRepository.save(ReconciliationRun.failed(kind, date,
                e.getClass().getSimpleName() + ": " + e.getMessage(), startedAt, LocalDateTime.now(clock))));
    }

    // 최근 days일 중 끝나지 않은 날짜 (오래된 순). 판정을 미룬 결제가 있던 날짜도 다시 대사
    List<LocalDate> pendingDates(ReconciliationKind kind, LocalDate lastClosed, int days) {
        List<LocalDate> dates = new ArrayList<>();
        for (int daysAgo = days - 1; daysAgo >= 0; daysAgo--) {
            LocalDate date = lastClosed.minusDays(daysAgo);
            if (!runRepository.existsByKindAndTargetDateAndStatusAndInProgressCount(kind, date,
                    ReconciliationRunStatus.COMPLETED, 0)) {
                dates.add(date);
            }
        }
        return dates;
    }

    // 최근 days일 중 성공한 대사가 한 번도 없는 날짜 수 (메트릭)
    int countOverdueDates(ReconciliationKind kind, LocalDate lastClosed, int days) {
        int overdue = 0;
        for (int daysAgo = 0; daysAgo < days; daysAgo++) {
            if (!runRepository.existsByKindAndTargetDateAndStatus(kind, lastClosed.minusDays(daysAgo),
                    ReconciliationRunStatus.COMPLETED)) {
                overdue++;
            }
        }
        return overdue;
    }

    private ReconciliationRun save(ReconciliationKind kind, LocalDate date, LocalDateTime startedAt, Result result) {
        LocalDateTime now = LocalDateTime.now(clock);
        // 열린 행을 잠금 — 관리자가 동시에 닫은 불일치를 다시 열린 상태로 덮어쓰지 않도록
        Map<String, List<ReconciliationMismatch>> open = new HashMap<>();
        mismatchRepository.findAllForUpdate(ReconciliationMismatchStatus.OPEN, ReconciliationMismatchType.of(kind))
                .forEach(m -> open.computeIfAbsent(m.getReferenceKey(), k -> new ArrayList<>()).add(m));

        Map<ReconciliationMismatch, ReconciliationMismatch.Finding> seenAgain = new HashMap<>();
        List<ReconciliationMismatch> resolved = new ArrayList<>();
        List<ReconciliationMismatch.Finding> added = new ArrayList<>();
        result.judged().forEach((key, findings) -> {
            List<ReconciliationMismatch> known = open.getOrDefault(key, List.of());
            for (ReconciliationMismatch mismatch : known) {
                findings.stream().filter(f -> f.type() == mismatch.getType()).findFirst()
                        .ifPresentOrElse(f -> seenAgain.put(mismatch, f), () -> resolved.add(mismatch));
            }
            for (ReconciliationMismatch.Finding finding : findings) {
                if (known.stream().noneMatch(m -> m.getType() == finding.type()) && !closedByAdmin(finding)) {
                    added.add(finding);
                }
            }
        });

        ReconciliationRun run = runRepository.save(ReconciliationRun.completed(kind, date, result.checked(),
                result.inProgress(), seenAgain.size() + added.size(), result.ignored(), result.totals(), startedAt, now));
        seenAgain.forEach((mismatch, finding) -> mismatch.seenAgain(run, finding));
        resolved.forEach(mismatch -> mismatch.resolve(run, now));
        added.forEach(finding -> mismatchRepository.save(new ReconciliationMismatch(run, finding)));
        return run;
    }

    private boolean closedByAdmin(ReconciliationMismatch.Finding finding) {
        return mismatchRepository.findFirstByReferenceKeyAndTypeAndStatusOrderByIdDesc(finding.referenceKey(),
                        finding.type(), ReconciliationMismatchStatus.CLOSED)
                .filter(closed -> closed.isSameAs(finding)).isPresent();
    }
}
