package com.sparta.springdeliverymini.service;

import com.sparta.springdeliverymini.dto.PageQuery;
import com.sparta.springdeliverymini.dto.ReconciliationMismatchResponse;
import com.sparta.springdeliverymini.dto.ReconciliationRunResponse;
import com.sparta.springdeliverymini.entity.ReconciliationKind;
import com.sparta.springdeliverymini.entity.ReconciliationMismatch;
import com.sparta.springdeliverymini.entity.ReconciliationMismatchStatus;
import com.sparta.springdeliverymini.entity.Role;
import com.sparta.springdeliverymini.entity.Store;
import com.sparta.springdeliverymini.entity.User;
import com.sparta.springdeliverymini.exception.ApiException;
import com.sparta.springdeliverymini.exception.ErrorCode;
import com.sparta.springdeliverymini.lock.LockUnavailableException;
import com.sparta.springdeliverymini.pg.TossPaymentsClient;
import com.sparta.springdeliverymini.repository.ReconciliationMismatchRepository;
import com.sparta.springdeliverymini.repository.ReconciliationRunRepository;
import com.sparta.springdeliverymini.repository.StoreRepository;
import com.sparta.springdeliverymini.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Slice;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

// 관리자 대사 — 실행·결과 조회 (V33 토스, V34 정산), 불일치 닫기 (V34)
// 클래스에 @Transactional이 없음: 대사 실행은 토스 응답을 기다리므로 트랜잭션(DB 커넥션)을 잡지 않음
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminReconciliationService {

    private static final Sort NEWEST_FIRST = Sort.by(Sort.Direction.DESC, "id");

    private final ReconciliationService reconciliationService;
    private final SettlementReconciliationService settlementReconciliationService;
    private final StoreRepository storeRepository;
    private final TransactionTemplate transactionTemplate;
    private final ReconciliationRunRepository runRepository;
    private final ReconciliationMismatchRepository mismatchRepository;
    private final TossPaymentsClient tossPaymentsClient;
    private final UserRepository userRepository;
    private final DemoAdminScope demoAdminScope;
    private final Clock clock;

    // 토스 조회에 실패하면 예외가 아니라 status=FAILED인 실행 기록을 돌려줌 (실패도 기록으로 남으므로)
    public ReconciliationRunResponse run(ReconciliationKind kind, LocalDate date, String username) {
        validateAdmin(username);
        if (!date.isBefore(LocalDate.now(clock))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "date: 거래가 끝난 어제까지의 날짜만 대사할 수 있습니다.");
        }
        LocalDate settlementClosed = settlementReconciliationService.lastClosedDate();
        if (kind == ReconciliationKind.SETTLEMENT && date.isAfter(settlementClosed)) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "date: 아직 정산 대사를 할 수 없는 날짜입니다. (" + settlementClosed + "까지 가능)");
        }
        if (kind == ReconciliationKind.TOSS && !tossPaymentsClient.enabled()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, ErrorCode.PG_NOT_CONFIGURED,
                    "토스페이먼츠 결제가 설정되지 않았습니다.");
        }
        try {
            return (kind == ReconciliationKind.TOSS ? reconciliationService.reconcile(date)
                    : settlementReconciliationService.reconcile(date)).map(ReconciliationRunResponse::from)
                    .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "다른 대사가 진행 중입니다. 잠시 후 다시 시도해 주세요."));
        } catch (LockUnavailableException e) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "지금은 대사를 실행할 수 없습니다. 잠시 후 다시 시도해 주세요.");
        }
    }

    public Slice<ReconciliationRunResponse> getRuns(PageQuery pageQuery, String username) {
        validateAdmin(username);
        return runRepository.findAllBy(pageQuery.toPageable(NEWEST_FIRST)).map(ReconciliationRunResponse::from);
    }

    public Slice<ReconciliationMismatchResponse> getMismatches(ReconciliationMismatchStatus status, PageQuery pageQuery,
                                                               String username) {
        validateAdmin(username);
        Slice<ReconciliationMismatch> mismatches =
                mismatchRepository.findAllByStatus(status, pageQuery.toPageable(NEWEST_FIRST));
        // 매장 이름은 한 번에 조회 (N+1 방지). 매장과 FK가 없어 지워진 매장이면 이름 없이 id만 보임
        Map<Long, String> names = storeRepository.findAllById(mismatches.stream()
                        .map(ReconciliationMismatch::getStoreId).filter(Objects::nonNull).distinct().toList()).stream()
                .collect(Collectors.toMap(Store::getId, Store::getName));
        return mismatches.map(m -> ReconciliationMismatchResponse.from(m,
                m.getStoreId() == null ? null : names.get(m.getStoreId())));
    }

    // 확인한 불일치 닫기 — 결제·정산 기록은 바꾸지 않고 처리자와 처리 내용만 남김
    public void closeMismatch(Long id, String note, String username) {
        User admin = validateAdmin(username);
        transactionTemplate.executeWithoutResult(status -> mismatchRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "불일치가 없습니다."))
                .close(admin, note, LocalDateTime.now(clock)));
        log.info("대사 불일치 닫음 mismatchId={}, actorId={}", id, admin.getId());
    }

    // SecurityConfig에서도 ADMIN만 허용하지만, 토큰 발급 후 역할이 바뀐 경우에 대비해 DB 기준으로 한 번 더 확인
    private User validateAdmin(String username) {
        User currentUser = userRepository.findByUsername(username)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "존재하지 않는 회원입니다."));
        if (currentUser.getRole() != Role.ADMIN) {
            throw new ApiException(HttpStatus.FORBIDDEN, "관리자만 대사를 관리할 수 있습니다.");
        }
        demoAdminScope.deny(currentUser, "데모 관리자는 대사 결과를 볼 수 없습니다. "
                + "대사 결과에는 다른 방문자의 결제가 함께 들어 있어, 데모 매장 데이터만 다루는 데모 관리자에게는 열지 않습니다.");
        return currentUser;
    }
}
