package com.sparta.springdeliverymini.service;

import com.sparta.springdeliverymini.config.DemoDataProperties;
import com.sparta.springdeliverymini.entity.Store;
import com.sparta.springdeliverymini.entity.User;
import com.sparta.springdeliverymini.exception.ApiException;
import com.sparta.springdeliverymini.exception.ErrorCode;
import com.sparta.springdeliverymini.repository.StoreRepository;
import com.sparta.springdeliverymini.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

// 방문자가 비밀번호 없이 들어오는 데모 관리자는 데모 회원과 데모 매장의 데이터만 다룬다.
// 다른 방문자가 가입하고 주문한 내용이 보이거나 바뀌지 않게 하기 위해서다. 일반 관리자는 제한하지 않는다.
// 목록은 데모 데이터만 걸러서 보여 주고, 단건 처리는 범위 밖이면 403이다.
@Component
@RequiredArgsConstructor
public class DemoAdminScope {

    private final DemoDataProperties properties;
    private final UserRepository userRepository;
    private final StoreRepository storeRepository;

    public boolean isDemoAdmin(User admin) {
        return properties.isDemoAdmin(admin.getUsername());
    }

    public Set<Long> demoStoreIds() {
        return userRepository.findByUsername(properties.ownerUsername())
                .map(owner -> Set.copyOf(storeRepository.findIdsByOwnerId(owner.getId())))
                .orElse(Set.of());
    }

    public List<String> demoUsernames() {
        return properties.demoUsernames();
    }

    public void requireStore(User admin, Long storeId) {
        // Set.copyOf로 만든 집합은 contains(null)에서 NPE가 난다
        if (isDemoAdmin(admin) && (storeId == null || !demoStoreIds().contains(storeId))) {
            throw outOfScope("데모 관리자는 데모 매장(데모 치킨·데모 분식)의 데이터만 처리할 수 있습니다.");
        }
    }

    public void requireStore(User admin, Store store) {
        requireStore(admin, store.getId());
    }

    public void requireUser(User admin, User target) {
        if (isDemoAdmin(admin) && !demoUsernames().contains(target.getUsername())) {
            throw outOfScope("데모 관리자는 데모 회원의 신청만 처리할 수 있습니다.");
        }
    }

    // reason은 완성된 문장으로 받는다. 기능 이름에 조사를 붙이면 "관리을(를)"처럼 어색해진다
    public void deny(User admin, String reason) {
        if (isDemoAdmin(admin)) {
            throw outOfScope(reason);
        }
    }

    // 한 방문자가 소셜 계정을 연결하거나 역할을 바꾸면 다음 방문자의 데모가 깨진다
    public void rejectPublicDemoAccount(User user, String reason) {
        if (properties.isPublicDemoAccount(user.getUsername())) {
            throw new ApiException(HttpStatus.FORBIDDEN, ErrorCode.DEMO_ACCOUNT_PROTECTED, reason);
        }
    }

    // 일반 관리자면 그대로 돌려준다
    public <T> List<T> filterByStore(User admin, List<T> items, Function<T, Long> storeIdOf) {
        if (!isDemoAdmin(admin)) {
            return items;
        }
        Set<Long> storeIds = demoStoreIds();
        return items.stream().filter(item -> storeIds.contains(storeIdOf.apply(item))).collect(Collectors.toList());
    }

    private ApiException outOfScope(String message) {
        return new ApiException(HttpStatus.FORBIDDEN, ErrorCode.DEMO_ADMIN_SCOPE, message);
    }
}
