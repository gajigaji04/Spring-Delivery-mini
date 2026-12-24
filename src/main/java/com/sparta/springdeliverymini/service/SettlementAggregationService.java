package com.sparta.springdeliverymini.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import com.sparta.springdeliverymini.entity.*;
import com.sparta.springdeliverymini.repository.*;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.TreeSet;

// 하루치 정산을 매장별로 집계해 PENDING으로 저장한다. 정산 기준은 docs/settlement-policy.md.
// 정산 1건은 그날 배달완료된 판매에서 아직 차감하지 않은 환불과 이월분을 뺀 것이다.
//
// - 매장마다 트랜잭션을 나눠 한 매장이 실패해도 나머지는 커밋한다. 같은 클래스의 @Transactional 메서드는 프록시를 거치지 않아 TransactionTemplate을 쓴다.
// - 매장 행을 잠가 같은 환불이나 이월분을 두 집계가 함께 차감하지 못하게 한다. 마지막에는 DB UNIQUE가 막는다.
// - 이미 있는 정산은 고치지 않는다. 늦게 들어온 환불은 다음 정산에서 차감한다.
// - 실패는 따로 기록하고, 다음 집계나 관리자 재집계가 성공하면 해결 처리한다.
@Slf4j
@Service
@RequiredArgsConstructor
public class SettlementAggregationService {

    private final PaymentRepository paymentRepository;
    private final SettlementRepository settlementRepository;
    private final StoreRepository storeRepository;
    private final SettlementRefundRepository settlementRefundRepository;
    private final PaymentRefundRepository paymentRefundRepository;
    private final SettlementCarryoverRepository settlementCarryoverRepository;
    private final SettlementStatusHistoryRepository settlementStatusHistoryRepository;
    private final SettlementAggregationFailureRepository settlementAggregationFailureRepository;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    // skipped는 이미 정산이 있거나 대상이 없는 매장 수
    public record DailyResult(LocalDate date, int created, int skipped, int failed) {
    }

    public enum Outcome {
        CREATED,
        ALREADY_EXISTS,
        NO_TARGET,
        FAILED
    }

    public record StoreResult(Long storeId, Outcome outcome, Long settlementId, String error) {
    }

    // 집계한 뒤 금액이 바뀌지 않도록 다음 날 01:00 전에는 집계하지 않는다
    public DailyResult aggregateDaily(LocalDate date) {
        List<StoreResult> results = aggregate(date, null, null);
        int created = 0;
        int skipped = 0;
        int failed = 0;
        for (StoreResult result : results) {
            switch (result.outcome()) {
                case CREATED -> created++;
                case FAILED -> failed++;
                default -> skipped++;
            }
        }
        return new DailyResult(date, created, skipped, failed);
    }

    // 정산이 없는 매장만 새로 집계한다. storeId가 null이면 그 날짜의 매장 전체
    public List<StoreResult> reaggregate(LocalDate date, Long storeId, User admin) {
        if (admin == null) {
            throw new IllegalArgumentException("재집계에는 처리자가 필요합니다.");
        }
        return aggregate(date, storeId, admin);
    }

    private List<StoreResult> aggregate(LocalDate date, Long onlyStoreId, User actor) {
        LocalDateTime now = LocalDateTime.now(clock);
        SettlementPeriod period = SettlementPeriod.of(date, date, now);

        Collection<Long> storeIds;
        if (onlyStoreId != null) {
            storeIds = List.of(onlyStoreId);
        } else {
            // 그날 판매가 없어도 차감할 환불이 있으면 정산을 만든다
            TreeSet<Long> targets = new TreeSet<>(paymentRepository.findSettlementStoreIds(period.start(), period.end()));
            targets.addAll(paymentRefundRepository.findUnsettledRefundStoreIds(period.end()));
            storeIds = targets;
        }

        List<StoreResult> results = new ArrayList<>();
        for (Long storeId : storeIds) {
            try {
                results.add(aggregateStore(storeId, period, now, actor));
            } catch (RuntimeException e) {
                // 한 매장의 오류가 나머지 집계를 막지 않게 한다
                log.error("정산 집계 실패 storeId={}, date={}", storeId, date, e);
                String error = describe(e);
                recordFailure(storeId, date, error, actor, now);
                results.add(new StoreResult(storeId, Outcome.FAILED, null, error));
            }
        }
        return results;
    }

    private StoreResult aggregateStore(Long storeId, SettlementPeriod period, LocalDateTime now, User actor) {
        try {
            return transactionTemplate.execute(status -> {
                // 이후 조회는 앞선 집계가 커밋한 결과를 본다
                Store store = storeRepository.findByIdForUpdate(storeId)
                        .orElseThrow(() -> new IllegalStateException("매장이 없습니다: " + storeId));

                // PENDING이어도 고치지 않는다. 늦게 들어온 환불은 다음 정산에서 차감한다
                if (settlementRepository.existsByStoreIdAndSettlementDate(storeId, period.from())) {
                    return new StoreResult(storeId, Outcome.ALREADY_EXISTS, null, null);
                }

                // 이월분만 있는 매장은 다음 판매나 환불이 있을 때 차감한다
                List<Payment> sales = paymentRepository.findSettlementTargets(storeId, period.start(), period.end());
                List<PaymentRefund> refunds = paymentRefundRepository.findUnsettledRefunds(storeId, period.end());
                if (sales.isEmpty() && refunds.isEmpty()) {
                    // 더 집계할 것이 없으므로 앞서 실패한 기록이 있으면 해결 처리한다
                    resolveFailure(storeId, period.from(), null, actor, now);
                    return new StoreResult(storeId, Outcome.NO_TARGET, null, null);
                }

                // 이 날짜보다 앞선 정산에서 넘어온 것만
                List<Settlement> carrySources = settlementRepository.findUnsettledCarryovers(storeId, period.from());
                long carriedIn = 0;
                for (Settlement source : carrySources) {
                    carriedIn = Math.addExact(carriedIn, source.getCarriedOutAmount());
                }

                // UNIQUE 위반을 여기서 받도록 바로 INSERT한다
                Settlement settlement = Settlement.aggregate(store, period.from(),
                        SettlementTotals.of(sales), SettlementTotals.ofRefunds(refunds), carriedIn, now);
                settlementRepository.saveAndFlush(settlement);

                // 정산에 적힌 환불, 이월 금액과 같은 대상을 연결한다
                settlementRefundRepository.saveAll(
                        refunds.stream().map(refund -> new SettlementRefund(settlement, refund)).toList());
                settlementCarryoverRepository.saveAll(
                        carrySources.stream().map(source -> new SettlementCarryover(source, settlement)).toList());

                settlementStatusHistoryRepository.save(SettlementStatusHistory.aggregated(settlement, actor, now));
                resolveFailure(storeId, period.from(), settlement, actor, now);
                settlementRefundRepository.flush();
                return new StoreResult(storeId, Outcome.CREATED, settlement.getId(), null);
            });
        } catch (DataIntegrityViolationException e) {
            // 다른 집계가 같은 정산을 먼저 저장한 경우만 건너뛰고, 다른 제약 위반은 실패로 기록한다
            if (settlementRepository.existsByStoreIdAndSettlementDate(storeId, period.from())) {
                return new StoreResult(storeId, Outcome.ALREADY_EXISTS, null, null);
            }
            throw e;
        }
    }

    private void resolveFailure(Long storeId, LocalDate date, Settlement settlement, User actor, LocalDateTime now) {
        settlementAggregationFailureRepository.findByStoreIdAndSettlementDate(storeId, date)
                .filter(SettlementAggregationFailure::isFailed)
                .ifPresent(failure -> failure.resolve(settlement, actor, now));
    }

    // 집계 트랜잭션은 이미 롤백됐으므로 새 트랜잭션으로 저장한다.
    // 그 사이 다른 집계가 성공했을 수 있어 매장 행을 잠그고 다시 확인한다
    private void recordFailure(Long storeId, LocalDate date, String error, User actor, LocalDateTime now) {
        try {
            transactionTemplate.executeWithoutResult(status -> {
                Store store = storeRepository.findByIdForUpdate(storeId).orElse(null);
                if (store == null || settlementRepository.existsByStoreIdAndSettlementDate(storeId, date)) {
                    return;
                }
                settlementAggregationFailureRepository.findByStoreIdAndSettlementDate(storeId, date)
                        .ifPresentOrElse(
                                failure -> failure.recordFailure(error, actor, now),
                                () -> settlementAggregationFailureRepository.save(
                                        new SettlementAggregationFailure(store, date, error, actor, now)));
            });
        } catch (RuntimeException e) {
            log.error("정산 집계 실패 기록 저장 실패 storeId={}, date={}", storeId, date, e);
        }
    }

    // DB 오류 상세에는 입력값이 들어 있을 수 있어 예외 종류와 제약 이름만 남긴다
    private static String describe(RuntimeException e) {
        String type = e.getClass().getSimpleName();
        if (e instanceof DataAccessException) {
            return (e.getCause() instanceof ConstraintViolationException cve && cve.getConstraintName() != null)
                    ? type + " constraint=" + cve.getConstraintName()
                    : type;
        }
        return e.getMessage() == null ? type : type + ": " + e.getMessage();
    }
}
