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

// 자동으로 판단하지 못한 승인 시도를 관리자가 처리한다.
// 다시 확인은 복구 작업에 되돌리기만 하고, 여기서 직접 결제를 기록하거나 취소하지 않는다.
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
            // 복구 작업이 돌지 않으면 되돌려도 확인되지 않고 목록에서만 사라진다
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

    // 복구 작업이 동시에 결론을 내면 뒤 요청은 409
    private PaymentAttempt findForUpdate(Long id) {
        return repository.findByIdForUpdate(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "승인 시도가 없습니다."));
    }

    // 토큰을 발급한 뒤 역할이 바뀌었을 수 있어 DB에서 다시 확인한다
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
