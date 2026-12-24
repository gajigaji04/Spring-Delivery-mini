package com.sparta.springdeliverymini.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import com.sparta.springdeliverymini.dto.SettlementAggregationFailureResponse;
import com.sparta.springdeliverymini.dto.SettlementReaggregationResponse;
import com.sparta.springdeliverymini.dto.SettlementResponse;
import com.sparta.springdeliverymini.dto.SettlementStatusHistoryResponse;
import com.sparta.springdeliverymini.entity.Role;
import com.sparta.springdeliverymini.entity.Settlement;
import com.sparta.springdeliverymini.entity.SettlementAggregationFailure;
import com.sparta.springdeliverymini.entity.SettlementAggregationFailureStatus;
import com.sparta.springdeliverymini.entity.SettlementPeriod;
import com.sparta.springdeliverymini.entity.SettlementStatus;
import com.sparta.springdeliverymini.entity.SettlementStatusHistory;
import com.sparta.springdeliverymini.entity.User;
import com.sparta.springdeliverymini.exception.ApiException;
import com.sparta.springdeliverymini.exception.InvalidSettlementStatusException;
import com.sparta.springdeliverymini.repository.SettlementAggregationFailureRepository;
import com.sparta.springdeliverymini.repository.SettlementRepository;
import com.sparta.springdeliverymini.repository.SettlementStatusHistoryRepository;
import com.sparta.springdeliverymini.repository.StoreRepository;
import com.sparta.springdeliverymini.repository.UserRepository;
import com.sparta.springdeliverymini.service.SettlementAggregationService.Outcome;
import com.sparta.springdeliverymini.service.SettlementAggregationService.StoreResult;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

// 관리자의 정산 조회, 확정, 지급, 재집계.
// 확정과 지급을 할 때마다 같은 트랜잭션에서 이력을 남긴다. 처리자는 요청 값이 아니라 인증된 관리자다.
@Slf4j
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class AdminSettlementService {

    private final SettlementRepository settlementRepository;
    private final SettlementStatusHistoryRepository settlementStatusHistoryRepository;
    private final SettlementAggregationFailureRepository settlementAggregationFailureRepository;
    private final StoreRepository storeRepository;
    private final UserRepository userRepository;
    private final SettlementAggregationService settlementAggregationService;
    private final DemoAdminScope demoAdminScope;
    private final Clock clock;

    public List<SettlementResponse> getSettlements(LocalDate date, SettlementStatus status, String username) {
        User admin = validateAdmin(username);
        List<Settlement> settlements = demoAdminScope.filterByStore(admin, (status == null)
                ? settlementRepository.findAllBySettlementDateOrderById(date)
                : settlementRepository.findAllBySettlementDateAndStatusOrderById(date, status),
                settlement -> settlement.getStore().getId());

        // 정산마다 이력을 따로 조회하지 않는다
        Map<Long, List<SettlementStatusHistory>> histories = settlements.isEmpty() ? Map.of()
                : settlementStatusHistoryRepository
                .findAllWithActor(settlements.stream().map(Settlement::getId).toList()).stream()
                .collect(Collectors.groupingBy(history -> history.getSettlement().getId()));
        return settlements.stream()
                .map(settlement -> SettlementResponse.from(settlement, histories.getOrDefault(settlement.getId(), List.of())))
                .toList();
    }

    // 관리자 화면이 데이터가 있는 날짜로 열리게 한다. 데모 관리자는 데모 매장 기준
    public Optional<LocalDate> getLatestSettlementDate(String username) {
        User admin = validateAdmin(username);
        if (!demoAdminScope.isDemoAdmin(admin)) {
            return settlementRepository.findLatestSettlementDate();
        }
        Set<Long> storeIds = demoAdminScope.demoStoreIds();
        return storeIds.isEmpty() ? Optional.empty() : settlementRepository.findLatestSettlementDateByStoreIds(storeIds);
    }

    // V11 전에 바뀐 상태는 이력이 없다
    public List<SettlementStatusHistoryResponse> getHistories(Long settlementId, String username) {
        User admin = validateAdmin(username);
        Settlement settlement = settlementRepository.findById(settlementId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "정산이 없습니다."));
        demoAdminScope.requireStore(admin, settlement.getStore());
        return settlementStatusHistoryRepository.findAllWithActor(List.of(settlementId)).stream()
                .map(SettlementStatusHistoryResponse::from)
                .toList();
    }

    public List<SettlementAggregationFailureResponse> getAggregationFailures(
            SettlementAggregationFailureStatus status, String username) {
        User admin = validateAdmin(username);
        List<SettlementAggregationFailure> failures = demoAdminScope.filterByStore(admin, (status == null)
                ? settlementAggregationFailureRepository.findAllByOrderByLastFailedAtDescIdDesc()
                : settlementAggregationFailureRepository.findAllByStatusOrderByLastFailedAtDescIdDesc(status),
                failure -> failure.getStore().getId());
        return failures.stream().map(SettlementAggregationFailureResponse::from).toList();
    }

    @Transactional
    public SettlementResponse confirm(Long settlementId, String username) {
        User admin = validateAdmin(username);
        Settlement settlement = findForUpdate(settlementId);
        demoAdminScope.requireStore(admin, settlement.getStore());
        SettlementStatus before = settlement.getStatus();
        settlement.confirm(LocalDateTime.now(clock));
        settlementStatusHistoryRepository.save(SettlementStatusHistory.confirmed(settlement, admin));
        log.info("정산 확정 settlementId={}, storeId={}, settlementDate={}, settlementAmount={}, status={}->{}, actorId={}",
                settlement.getId(), settlement.getStore().getId(), settlement.getSettlementDate(),
                settlement.getSettlementAmount(), before, settlement.getStatus(), admin.getId());
        return toResponse(settlement);
    }

    // 이미 지급된 정산이면 409
    @Transactional
    public SettlementResponse pay(Long settlementId, String username) {
        User admin = validateAdmin(username);
        Settlement settlement = findForUpdate(settlementId);
        demoAdminScope.requireStore(admin, settlement.getStore());
        SettlementStatus before = settlement.getStatus();
        settlement.markPaid(LocalDateTime.now(clock));
        settlementStatusHistoryRepository.save(SettlementStatusHistory.paid(settlement, admin));
        log.info("정산 지급 settlementId={}, storeId={}, settlementDate={}, settlementAmount={}, status={}->{}, actorId={}",
                settlement.getId(), settlement.getStore().getId(), settlement.getSettlementDate(),
                settlement.getSettlementAmount(), before, settlement.getStatus(), admin.getId());
        return toResponse(settlement);
    }

    // 정산이 없는 매장만 새로 집계한다. 매장을 지정했는데 이미 정산이 있으면 409.
    // 집계는 매장마다 따로 커밋해야 하므로 여기서 트랜잭션을 열지 않는다
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public SettlementReaggregationResponse reaggregate(LocalDate date, Long storeId, String username) {
        User admin = validateAdmin(username);
        // 매장 없이 요청하면 다른 방문자의 매장까지 집계된다
        if (demoAdminScope.isDemoAdmin(admin)) {
            demoAdminScope.requireStore(admin, storeId);
        }

        LocalDate lastClosed = SettlementPeriod.lastConfirmedDate(LocalDateTime.now(clock));
        if (date.isAfter(lastClosed)) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "아직 집계할 수 없는 날짜입니다: " + date + " (" + lastClosed + "까지 집계 가능)");
        }
        if (storeId != null && !storeRepository.existsById(storeId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "매장이 없습니다.");
        }

        List<StoreResult> results = settlementAggregationService.reaggregate(date, storeId, admin);

        // 매장을 지정한 요청은 조용히 건너뛰지 않고 이유를 알려 준다
        if (storeId != null && results.stream().anyMatch(result -> result.outcome() == Outcome.ALREADY_EXISTS)) {
            String status = settlementRepository.findByStoreIdAndSettlementDate(storeId, date)
                    .map(settlement -> settlement.getStatus().name())
                    .orElse("알 수 없음");
            throw new InvalidSettlementStatusException(
                    "이미 정산이 있는 매장·날짜는 재집계할 수 없습니다. 현재 상태: " + status);
        }

        SettlementReaggregationResponse response = SettlementReaggregationResponse.of(date, results);
        log.info("정산 재집계 date={}, storeId={}, created={}, skipped={}, failed={}, actorId={}",
                date, storeId, response.created(), response.skipped(), response.failed(), admin.getId());
        return response;
    }

    // 토큰을 발급한 뒤 역할이 바뀌었을 수 있어 DB에서 다시 확인한다
    private User validateAdmin(String username) {
        User currentUser = userRepository.findByUsername(username)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "존재하지 않는 회원입니다."));
        if (currentUser.getRole() != Role.ADMIN) {
            throw new ApiException(HttpStatus.FORBIDDEN, "관리자만 정산을 관리할 수 있습니다.");
        }
        return currentUser;
    }

    // 동시에 확정하거나 지급해도 한 번만 성공하도록 행을 잠근다
    private Settlement findForUpdate(Long settlementId) {
        return settlementRepository.findByIdForUpdate(settlementId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "정산이 없습니다."));
    }

    // 방금 저장한 이력도 조회 전에 flush되어 함께 나온다
    private SettlementResponse toResponse(Settlement settlement) {
        return SettlementResponse.from(settlement,
                settlementStatusHistoryRepository.findAllWithActor(List.of(settlement.getId())));
    }
}
