package com.sparta.springdeliverymini.service;

import lombok.RequiredArgsConstructor;
import com.sparta.springdeliverymini.dto.PageQuery;
import com.sparta.springdeliverymini.dto.StoreCreateRequest;
import com.sparta.springdeliverymini.dto.StoreResponse;
import com.sparta.springdeliverymini.dto.StoreUpdateRequest;
import com.sparta.springdeliverymini.entity.Role;
import com.sparta.springdeliverymini.entity.Store;
import com.sparta.springdeliverymini.entity.User;
import com.sparta.springdeliverymini.exception.ApiException;
import com.sparta.springdeliverymini.repository.StoreRepository;
import com.sparta.springdeliverymini.repository.UserRepository;
import org.springframework.data.domain.Slice;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class StoreService {

    private final StoreRepository storeRepository;
    private final UserRepository userRepository;

    @Transactional
    public StoreResponse createStore(StoreCreateRequest request, String username) {
        User owner = userRepository.findByUsername(username)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "존재하지 않는 회원입니다."));

        // 토큰을 발급한 뒤 역할이 바뀌었을 수 있어 DB에서 다시 확인한다
        if (owner.getRole() != Role.OWNER) {
            throw new ApiException(HttpStatus.FORBIDDEN, "OWNER만 매장을 생성할 수 있습니다.");
        }

        Store store = new Store(request.name(), owner);
        return StoreResponse.from(storeRepository.save(store));
    }

    // JPA는 매장 행의 모든 컬럼을 UPDATE한다. 잠그지 않으면 관리자가 동시에 바꾼 수수료율을 이전 값으로 되돌릴 수 있다
    @Transactional
    public StoreResponse updateStore(Long storeId, StoreUpdateRequest request, String username) {
        User owner = userRepository.findByUsername(username)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "존재하지 않는 회원입니다."));
        if (owner.getRole() != Role.OWNER) {
            throw new ApiException(HttpStatus.FORBIDDEN, "OWNER만 가게 정보를 수정할 수 있습니다.");
        }
        Store store = requireOwned(storeRepository.findByIdForUpdate(storeId), owner);
        store.updateInfo(request.name(), request.description());
        storeRepository.flush(); // 응답에 새 수정 시각이 들어가도록 먼저 반영한다
        return StoreResponse.from(store);
    }

    public Slice<StoreResponse> getStores(PageQuery pageQuery) {
        return storeRepository.findAllBy(pageQuery.toPageable())
                .map(StoreResponse::from);
    }

    public StoreResponse getStore(Long id) {
        return StoreResponse.from(findStore(id));
    }

    // 매장이 없으면 404, 다른 사장님의 매장이면 403
    public Store getOwnedStore(Long storeId, User user) {
        return requireOwned(storeRepository.findById(storeId), user);
    }

    private static Store requireOwned(Optional<Store> found, User user) {
        Store store = found.orElseThrow(StoreService::notFound);
        if (!store.isOwnedBy(user)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "본인 매장이 아닙니다.");
        }
        return store;
    }

    private Store findStore(Long id) {
        return storeRepository.findById(id).orElseThrow(StoreService::notFound);
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "매장이 없습니다.");
    }
}
