package com.sparta.springdeliverymini.service;

import lombok.RequiredArgsConstructor;
import com.sparta.springdeliverymini.dto.MySettlementResponse;
import com.sparta.springdeliverymini.dto.OwnerSettlementDetailResponse;
import com.sparta.springdeliverymini.dto.OwnerSettlementListResponse;
import com.sparta.springdeliverymini.dto.OwnerSettlementResponse;
import com.sparta.springdeliverymini.dto.PageQuery;
import com.sparta.springdeliverymini.dto.SettlementItemResponse;
import com.sparta.springdeliverymini.entity.*;
import com.sparta.springdeliverymini.exception.ApiException;
import com.sparta.springdeliverymini.repository.*;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.domain.SliceImpl;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

// 저장된 일 정산을 보여 준다. SettlementService는 결제로 다시 계산한 기간 내역이고, 여기는 실제 지급액과 이월이 담긴 기록이다
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class OwnerSettlementService {

    private final SettlementRepository settlementRepository;
    private final SettlementRefundRepository settlementRefundRepository;
    private final SettlementCarryoverRepository settlementCarryoverRepository;
    private final PaymentRepository paymentRepository;
    private final UserRepository userRepository;
    private final StoreRepository storeRepository;
    private final StoreService storeService;

    // 최대 31일. 확정 대기도 포함한다
    public OwnerSettlementListResponse getDailySettlements(Long storeId, LocalDate from, LocalDate to,
                                                           SettlementStatus status, String username) {
        Store store = ownedStore(storeId, username);

        SettlementPeriod period;
        try {
            period = SettlementPeriod.range(from, to);
        } catch (IllegalArgumentException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, e.getMessage());
        }

        List<Settlement> settlements = status == null
                ? settlementRepository.findAllByStoreIdAndSettlementDateBetweenOrderBySettlementDate(
                        store.getId(), period.from(), period.to())
                : settlementRepository.findAllByStoreIdAndSettlementDateBetweenAndStatusOrderBySettlementDate(
                        store.getId(), period.from(), period.to(), status);

        return new OwnerSettlementListResponse(store.getId(), store.getName(), period.from(), period.to(),
                settlements.stream().map(OwnerSettlementResponse::from).toList());
    }

    // 본인 매장을 먼저 찾은 뒤 그 매장들의 정산만 조회한다. 페이징하므로 기간 제한은 없다
    public Slice<MySettlementResponse> getMySettlements(String username, Long storeId, SettlementStatus status,
                                                        LocalDate from, LocalDate to, PageQuery pageQuery) {
        User owner = currentOwner(username);
        if (from != null && to != null && from.isAfter(to)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "시작일은 종료일보다 늦을 수 없습니다.");
        }

        // 여기서 읽은 매장은 영속성 컨텍스트에 있어 아래에서 매장을 꺼낼 때 추가 조회가 없다
        List<Store> stores = storeId != null
                ? List.of(storeService.getOwnedStore(storeId, owner))
                : storeRepository.findAllByOwnerId(owner.getId());
        Pageable pageable = pageQuery.toPageable();
        if (stores.isEmpty()) {
            // 빈 IN 목록으로 조회하지 않는다
            return new SliceImpl<>(List.of(), pageable, false);
        }

        List<Long> storeIds = stores.stream().map(Store::getId).toList();
        return settlementRepository
                .findBy(mySettlementsSpec(storeIds, status, from, to), query -> query.slice(pageable))
                .map(MySettlementResponse::from);
    }

    // 값이 있는 조건만 붙인다
    private static Specification<Settlement> mySettlementsSpec(List<Long> storeIds, SettlementStatus status,
                                                               LocalDate from, LocalDate to) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(root.get("store").get("id").in(storeIds));
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            if (from != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("settlementDate"), from));
            }
            if (to != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("settlementDate"), to));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    // 다른 매장의 정산이면 그런 정산이 있는지도 드러내지 않도록 404
    public OwnerSettlementDetailResponse getDailySettlement(Long storeId, Long settlementId, String username) {
        Store store = ownedStore(storeId, username);

        Settlement settlement = settlementRepository.findByIdAndStoreId(settlementId, store.getId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "정산이 없습니다."));

        // 집계와 같은 조회를 써야 판매 합계와 내역이 맞는다
        LocalDate date = settlement.getSettlementDate();
        List<SettlementItemResponse> sales = paymentRepository
                .findSettlementTargets(store.getId(), date.atStartOfDay(), date.plusDays(1).atStartOfDay())
                .stream().map(SettlementItemResponse::from).toList();

        return OwnerSettlementDetailResponse.of(
                settlement,
                sales,
                settlementRefundRepository.findDeductionsWithPayment(settlement.getId()),
                settlementCarryoverRepository.findCarriedIn(settlement.getId()),
                settlementCarryoverRepository.findCarriedOut(settlement.getId()).orElse(null));
    }

    private Store ownedStore(Long storeId, String username) {
        return storeService.getOwnedStore(storeId, currentOwner(username));
    }

    private User currentOwner(String username) {
        User currentUser = userRepository.findByUsername(username)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "존재하지 않는 회원입니다."));
        // 토큰을 발급한 뒤 역할이 바뀌었을 수 있어 다시 확인한다
        if (currentUser.getRole() != Role.OWNER) {
            throw new ApiException(HttpStatus.FORBIDDEN, "OWNER만 정산을 조회할 수 있습니다.");
        }
        return currentUser;
    }
}
