package com.sparta.springdeliverymini.service;

import lombok.RequiredArgsConstructor;
import com.sparta.springdeliverymini.dto.StoreSettlementResponse;
import com.sparta.springdeliverymini.entity.Payment;
import com.sparta.springdeliverymini.entity.PaymentRefund;
import com.sparta.springdeliverymini.entity.Role;
import com.sparta.springdeliverymini.entity.SettlementPeriod;
import com.sparta.springdeliverymini.entity.Store;
import com.sparta.springdeliverymini.entity.User;
import com.sparta.springdeliverymini.exception.ApiException;
import com.sparta.springdeliverymini.repository.PaymentRefundRepository;
import com.sparta.springdeliverymini.repository.PaymentRepository;
import com.sparta.springdeliverymini.repository.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class SettlementService {

    private final PaymentRepository paymentRepository;
    private final PaymentRefundRepository paymentRefundRepository;
    private final UserRepository userRepository;
    private final StoreService storeService;
    private final Clock clock;

    // 확정된 날짜만 조회할 수 있다
    public StoreSettlementResponse getStoreSettlement(Long storeId, LocalDate from, LocalDate to, String username) {
        User currentUser = userRepository.findByUsername(username)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "존재하지 않는 회원입니다."));

        // 토큰을 발급한 뒤 역할이 바뀌었을 수 있어 DB에서 다시 확인한다
        if (currentUser.getRole() != Role.OWNER) {
            throw new ApiException(HttpStatus.FORBIDDEN, "OWNER만 정산을 조회할 수 있습니다.");
        }

        Store store = storeService.getOwnedStore(storeId, currentUser);

        SettlementPeriod period;
        try {
            period = SettlementPeriod.of(from, to, LocalDateTime.now(clock));
        } catch (IllegalArgumentException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, e.getMessage());
        }

        // 판매는 나중에 환불돼도 포함하므로 한 번 조회한 금액이 바뀌지 않는다
        List<Payment> sales = paymentRepository.findSettlementTargets(store.getId(), period.start(), period.end());
        List<PaymentRefund> refunds = paymentRefundRepository.findRefundsInPeriod(store.getId(), period.start(),
                period.end());
        return StoreSettlementResponse.of(store, period, sales, refunds);
    }
}
