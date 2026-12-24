package com.sparta.springdeliverymini.service;

import lombok.RequiredArgsConstructor;
import com.sparta.springdeliverymini.config.PaymentFeeProperties;
import com.sparta.springdeliverymini.dto.AdminStoreFeeRateResponse;
import com.sparta.springdeliverymini.entity.Role;
import com.sparta.springdeliverymini.entity.Store;
import com.sparta.springdeliverymini.entity.StoreFeeRateHistory;
import com.sparta.springdeliverymini.entity.User;
import com.sparta.springdeliverymini.exception.ApiException;
import com.sparta.springdeliverymini.repository.StoreFeeRateHistoryRepository;
import com.sparta.springdeliverymini.repository.StoreRepository;
import com.sparta.springdeliverymini.repository.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Objects;

// 매장별 수수료율 설정. 이후 결제부터 적용하고 이미 저장된 결제와 정산은 바꾸지 않는다
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class AdminStoreService {

    private final StoreRepository storeRepository;
    private final UserRepository userRepository;
    private final PaymentFeeProperties feeProperties;
    private final StoreFeeRateHistoryRepository feeRateHistoryRepository;
    private final Clock clock;
    private final DemoAdminScope demoAdminScope;

    @Transactional
    public AdminStoreFeeRateResponse changeFeeRate(Long storeId, BigDecimal feeRate, String username) {
        User admin = validateAdmin(username);
        Store store = lockStore(storeId);
        demoAdminScope.requireStore(admin, store);
        BigDecimal previous = store.getFeeRate();
        store.changeFeeRate(feeRate);
        recordChange(store, previous, admin);
        return AdminStoreFeeRateResponse.of(store, feeProperties.rate());
    }

    // 이미 해제된 매장이어도 성공으로 응답한다
    @Transactional
    public AdminStoreFeeRateResponse clearFeeRate(Long storeId, String username) {
        User admin = validateAdmin(username);
        Store store = lockStore(storeId);
        demoAdminScope.requireStore(admin, store);
        BigDecimal previous = store.getFeeRate();
        store.clearFeeRate();
        recordChange(store, previous, admin);
        return AdminStoreFeeRateResponse.of(store, feeProperties.rate());
    }

    // 값이 그대로면 이력을 남기지 않는다. 둘 다 소수점 4자리로 맞춰져 있어 equals로 비교할 수 있다
    private void recordChange(Store store, BigDecimal previous, User admin) {
        if (!Objects.equals(previous, store.getFeeRate())) {
            feeRateHistoryRepository.save(new StoreFeeRateHistory(store, previous, admin, LocalDateTime.now(clock)));
        }
    }

    // 두 관리자가 동시에 바꿔도 이력의 이전 값이 이어지도록 행을 잠근다
    private Store lockStore(Long storeId) {
        return storeRepository.findByIdForUpdate(storeId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "매장이 없습니다."));
    }

    // 토큰을 발급한 뒤 역할이 바뀌었을 수 있어 DB에서 다시 확인한다
    private User validateAdmin(String username) {
        User currentUser = userRepository.findByUsername(username)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "존재하지 않는 회원입니다."));
        if (currentUser.getRole() != Role.ADMIN) {
            throw new ApiException(HttpStatus.FORBIDDEN, "관리자만 수수료율을 변경할 수 있습니다.");
        }
        return currentUser;
    }
}
