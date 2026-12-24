package com.sparta.springdeliverymini.service;

import com.sparta.springdeliverymini.entity.Role;
import com.sparta.springdeliverymini.entity.User;
import com.sparta.springdeliverymini.exception.ApiException;
import com.sparta.springdeliverymini.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 실시간 알림을 구독하기 전에 권한을 확인한다.
// 구독 경로는 open-in-view에서 빠져 있어 이 트랜잭션이 끝나면 커넥션을 돌려준다. 그래서 엔티티 대신 id만 돌려준다
@Service
@RequiredArgsConstructor
public class OwnerOrderStreamService {

    private final UserRepository userRepository;
    private final StoreService storeService;

    @Transactional(readOnly = true)
    public Long authorize(String username, Long storeId) {
        User currentUser = userRepository.findByUsername(username)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "존재하지 않는 회원입니다."));
        // 토큰을 발급한 뒤 역할이 바뀌었을 수 있어 DB에서 다시 확인한다
        if (currentUser.getRole() != Role.OWNER) {
            throw new ApiException(HttpStatus.FORBIDDEN, "OWNER만 실시간 주문 알림을 구독할 수 있습니다.");
        }
        if (storeId != null) {
            storeService.getOwnedStore(storeId, currentUser);
        }
        return currentUser.getId();
    }
}
