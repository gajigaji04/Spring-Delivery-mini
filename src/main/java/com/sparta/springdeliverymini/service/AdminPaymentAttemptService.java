package com.sparta.springdeliverymini.service;

import com.sparta.springdeliverymini.dto.PageQuery;
import com.sparta.springdeliverymini.dto.PaymentAttemptResponse;
import com.sparta.springdeliverymini.entity.PaymentAttempt;
import com.sparta.springdeliverymini.entity.PaymentAttemptStatus;
import com.sparta.springdeliverymini.entity.Role;
import com.sparta.springdeliverymini.entity.User;
import com.sparta.springdeliverymini.exception.ApiException;
import com.sparta.springdeliverymini.exception.ErrorCode;
import com.sparta.springdeliverymini.pg.TossPaymentsClient;
import com.sparta.springdeliverymini.repository.PaymentAttemptRepository;
import com.sparta.springdeliverymini.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Slice;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;

// 자동으로 판단하지 못한 승인 시도(NEEDS_REVIEW)의 관리자 처리 (V34)
// - 다시 확인: 복구 작업(PaymentRecoveryProcessor)에 되돌림. 여기서 결제를 직접 기록·취소하지 않음 → 돈을 움직이는 경로는 하나
// - 닫기: 토스 관리자 화면에서 직접 처리한 뒤 근거를 남김. 돈이 남아 있으면 토스 대사가 PG_ONLY로 다시 찾음
@Slf4j
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class AdminPaymentAttemptService {

    private static final Sort NEWEST_FIRST = Sort.by(Sort.Direction.DESC, "id");

    private final PaymentAttemptRepository repository;
    private final TossPaymentsClient tossPaymentsClient;
    private final UserRepository userRepository;
    private final DemoAdminScope demoAdminScope;
    private final Clock clock;

    public Slice<PaymentAttemptResponse> getAttempts(PaymentAttemptStatus status, PageQuery pageQuery, String username) {
        validateAdmin(username);
        return repository.findAllByStatus(status, pageQuery.toPageable(NEWEST_FIRST)).map(PaymentAttemptResponse::from);
    }

    @Transactional
    public PaymentAttemptResponse recheck(Long id, String username) {
        User admin = validateAdmin(username);
        if (!tossPaymentsClient.enabled()) {
            // 복구 작업이 돌지 않는 상태 → 되돌리면 확인되지 않은 채 확인 필요 목록에서만 사라짐
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, ErrorCode.PG_NOT_CONFIGURED,
                    "토스페이먼츠 결제가 설정되지 않았습니다.");
        }
        PaymentAttempt attempt = findForUpdate(id);
        attempt.requestRecheck(admin, LocalDateTime.now(clock));
        log.info("승인 시도 다시 확인 요청 attemptId={}, actorId={}", id, admin.getId());
        return PaymentAttemptResponse.from(attempt);
    }

    @Transactional
    public PaymentAttemptResponse close(Long id, String note, String username) {
        User admin = validateAdmin(username);
        PaymentAttempt attempt = findForUpdate(id);
        attempt.close(admin, note, LocalDateTime.now(clock));
        log.info("승인 시도 닫음 attemptId={}, actorId={}", id, admin.getId());
        return PaymentAttemptResponse.from(attempt);
    }

    // 고객 재시도·복구 작업과 같은 행 잠금 → 동시에 결론이 나면 뒤 요청은 바뀐 상태를 보고 409
    private PaymentAttempt findForUpdate(Long id) {
        return repository.findByIdForUpdate(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "승인 시도가 없습니다."));
    }

    // SecurityConfig에서도 ADMIN만 허용하지만, 토큰 발급 후 역할이 바뀐 경우에 대비해 DB 기준으로 한 번 더 확인
    private User validateAdmin(String username) {
        User currentUser = userRepository.findByUsername(username)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "존재하지 않는 회원입니다."));
        if (currentUser.getRole() != Role.ADMIN) {
            throw new ApiException(HttpStatus.FORBIDDEN, "관리자만 결제 승인을 확인할 수 있습니다.");
        }
        demoAdminScope.deny(currentUser, "데모 관리자는 확인이 필요한 결제를 볼 수 없습니다. "
                + "다른 방문자의 결제가 함께 들어 있어, 데모 매장 데이터만 다루는 데모 관리자에게는 열지 않습니다.");
        return currentUser;
    }
}
