package com.sparta.springdeliverymini.service;

import com.sparta.springdeliverymini.dto.PageQuery;
import com.sparta.springdeliverymini.dto.ReconciliationMismatchResponse;
import com.sparta.springdeliverymini.dto.ReconciliationRunResponse;
import com.sparta.springdeliverymini.entity.ReconciliationMismatchStatus;
import com.sparta.springdeliverymini.entity.Role;
import com.sparta.springdeliverymini.entity.User;
import com.sparta.springdeliverymini.exception.ApiException;
import com.sparta.springdeliverymini.exception.ErrorCode;
import com.sparta.springdeliverymini.lock.LockUnavailableException;
import com.sparta.springdeliverymini.pg.TossPaymentsClient;
import com.sparta.springdeliverymini.repository.ReconciliationMismatchRepository;
import com.sparta.springdeliverymini.repository.ReconciliationRunRepository;
import com.sparta.springdeliverymini.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Slice;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;

// 관리자 토스 대사 — 실행·결과 조회 (V33)
// 클래스에 @Transactional이 없음: 대사 실행은 토스 응답을 기다리므로 트랜잭션(DB 커넥션)을 잡지 않음
@Service
@RequiredArgsConstructor
public class AdminReconciliationService {

    private static final Sort NEWEST_FIRST = Sort.by(Sort.Direction.DESC, "id");

    private final ReconciliationService reconciliationService;
    private final ReconciliationRunRepository runRepository;
    private final ReconciliationMismatchRepository mismatchRepository;
    private final TossPaymentsClient tossPaymentsClient;
    private final UserRepository userRepository;
    private final DemoAdminScope demoAdminScope;
    private final Clock clock;

    // 토스 조회에 실패하면 예외가 아니라 status=FAILED인 실행 기록을 돌려줌 (실패도 기록으로 남으므로)
    public ReconciliationRunResponse run(LocalDate date, String username) {
        validateAdmin(username);
        if (!date.isBefore(LocalDate.now(clock))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "date: 거래가 끝난 어제까지의 날짜만 대사할 수 있습니다.");
        }
        if (!tossPaymentsClient.enabled()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, ErrorCode.PG_NOT_CONFIGURED,
                    "토스페이먼츠 결제가 설정되지 않았습니다.");
        }
        try {
            return reconciliationService.reconcile(date).map(ReconciliationRunResponse::from)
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
        return mismatchRepository.findAllByStatus(status, pageQuery.toPageable(NEWEST_FIRST))
                .map(ReconciliationMismatchResponse::from);
    }

    // SecurityConfig에서도 ADMIN만 허용하지만, 토큰 발급 후 역할이 바뀐 경우에 대비해 DB 기준으로 한 번 더 확인
    private void validateAdmin(String username) {
        User currentUser = userRepository.findByUsername(username)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "존재하지 않는 회원입니다."));
        if (currentUser.getRole() != Role.ADMIN) {
            throw new ApiException(HttpStatus.FORBIDDEN, "관리자만 대사를 관리할 수 있습니다.");
        }
        demoAdminScope.deny(currentUser, "데모 관리자는 토스 대사를 볼 수 없습니다. "
                + "대사 결과에는 다른 방문자의 결제가 함께 들어 있어, 데모 매장 데이터만 다루는 데모 관리자에게는 열지 않습니다.");
    }
}
