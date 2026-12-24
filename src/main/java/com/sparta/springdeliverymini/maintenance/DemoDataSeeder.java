package com.sparta.springdeliverymini.maintenance;

import com.sparta.springdeliverymini.config.DemoDataProperties;
import com.sparta.springdeliverymini.config.PaymentFeeProperties;
import com.sparta.springdeliverymini.entity.DeliveryAddress;
import com.sparta.springdeliverymini.entity.Menu;
import com.sparta.springdeliverymini.entity.Order;
import com.sparta.springdeliverymini.entity.OrderStatus;
import com.sparta.springdeliverymini.entity.OwnerApplication;
import com.sparta.springdeliverymini.entity.Payment;
import com.sparta.springdeliverymini.entity.PaymentMethod;
import com.sparta.springdeliverymini.entity.Role;
import com.sparta.springdeliverymini.entity.Settlement;
import com.sparta.springdeliverymini.entity.SettlementPeriod;
import com.sparta.springdeliverymini.entity.SettlementStatus;
import com.sparta.springdeliverymini.entity.SettlementStatusHistory;
import com.sparta.springdeliverymini.entity.Store;
import com.sparta.springdeliverymini.entity.User;
import com.sparta.springdeliverymini.repository.MenuRepository;
import com.sparta.springdeliverymini.repository.OrderRepository;
import com.sparta.springdeliverymini.repository.OwnerApplicationRepository;
import com.sparta.springdeliverymini.repository.PaymentRepository;
import com.sparta.springdeliverymini.repository.SettlementRepository;
import com.sparta.springdeliverymini.repository.SettlementStatusHistoryRepository;
import com.sparta.springdeliverymini.repository.StoreRepository;
import com.sparta.springdeliverymini.repository.UserRepository;
import com.sparta.springdeliverymini.service.SettlementAggregationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

// 배포 데모 데이터. 새 배포 DB가 비어 있으면 볼 것이 없어 기동할 때 한 번 만든다. 자세한 내용은 docs/operations.md 9장.
//
// - 1단계는 회원, 매장, 오늘 주문이고 2단계는 승인 대기 신청과 지난 3일 정산이다. 단계마다 아이디가 이미 있으면 건너뛴다.
// - 화면과 같은 엔티티 메서드로 만들되, 지난 일이라 알림 이벤트는 만들지 않는다.
// - 초기화하면 데모 매장에 딸린 데이터만 지우고 다시 만든다. 결제와 정산 기록을 지우는 유일한 예외다.
// - 데모 회원은 지우지 않아 지금 로그인한 방문자의 세션이 끊기지 않는다.
@Slf4j
@Component
@ConditionalOnProperty(name = "demo-data.enabled", havingValue = "true")
@RequiredArgsConstructor
public class DemoDataSeeder implements ApplicationRunner {

    private static final Map<String, List<MenuSeed>> STORES = Map.of(
            "데모 치킨", List.of(
                    new MenuSeed("후라이드치킨", 18_000, "바삭한 기본 후라이드"),
                    new MenuSeed("양념치킨", 19_000, "달콤매콤 양념"),
                    new MenuSeed("콜라 1.25L", 2_500, null)),
            "데모 분식", List.of(
                    new MenuSeed("떡볶이", 5_000, "쌀떡 기본 맵기"),
                    new MenuSeed("김밥", 4_000, null),
                    new MenuSeed("순대", 4_500, "내장 포함")));

    private final DemoDataProperties properties;
    private final PaymentFeeProperties feeProperties;
    private final UserRepository userRepository;
    private final OwnerApplicationRepository ownerApplicationRepository;
    private final StoreRepository storeRepository;
    private final MenuRepository menuRepository;
    private final OrderRepository orderRepository;
    private final PaymentRepository paymentRepository;
    private final SettlementRepository settlementRepository;
    private final SettlementStatusHistoryRepository settlementStatusHistoryRepository;
    private final SettlementAggregationService settlementAggregationService;
    private final PasswordEncoder passwordEncoder;
    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    @Override
    public void run(ApplicationArguments args) {
        if (userRepository.existsByUsername(properties.ownerUsername())) {
            log.info("데모 기본 데이터가 이미 있어 건너뜀 ({})", properties);
        } else if (inTransaction("기본", () -> {
            seed();
            return true;
        }) == null) {
            return;
        }

        if (userRepository.existsByUsername(properties.applicantUsername())) {
            log.info("데모 정산 데이터가 이미 있어 건너뜀");
            return;
        }
        List<LocalDate> dates = inTransaction("정산용 주문", this::seedHistory);
        if (dates != null) {
            settleHistory(dates);
        }
    }

    // 다른 인스턴스가 먼저 만들었으면 null을 돌려주고 기동은 계속한다
    private <T> T inTransaction(String name, Supplier<T> work) {
        try {
            T result = transactionTemplate.execute(status -> work.get());
            log.info("데모 {} 데이터 생성 완료 ({})", name, properties);
            return result;
        } catch (DataIntegrityViolationException e) {
            log.info("데모 {} 데이터를 다른 인스턴스가 먼저 만들어 건너뜀", name);
            return null;
        }
    }

    void seed() {
        LocalDateTime now = LocalDateTime.now(clock);
        String demoPassword = passwordEncoder.encode(properties.password());

        // 운영자가 먼저 만든 관리자가 있으면 그대로 쓴다
        User admin = userRepository.findByUsername(properties.adminUsername()).orElseGet(() ->
                userRepository.save(new User(properties.adminUsername(),
                        StringUtils.hasText(properties.adminPassword())
                                ? passwordEncoder.encode(properties.adminPassword()) : null,
                        Role.ADMIN)));

        // 실제 전환과 같이 신청과 승인을 거친다
        User owner = userRepository.save(new User(properties.ownerUsername(), demoPassword, Role.CUSTOMER));
        OwnerApplication application = new OwnerApplication(owner, "데모 상회", now.minusMinutes(30));
        application.approve(admin, now.minusMinutes(20));
        ownerApplicationRepository.save(application);

        User customer = userRepository.save(new User(properties.customerUsername(), demoPassword, Role.CUSTOMER));
        seedStores(owner, customer, now);
    }

    private void seedStores(User owner, User customer, LocalDateTime now) {
        Store chicken = null;
        Store snack = null;
        for (Map.Entry<String, List<MenuSeed>> entry : STORES.entrySet()) {
            Store store = storeRepository.save(new Store(entry.getKey(), owner));
            for (MenuSeed seed : entry.getValue()) {
                menuRepository.save(new Menu(seed.name(), seed.price(), seed.description(), store));
            }
            if (entry.getKey().equals("데모 치킨")) {
                chicken = store;
            } else {
                snack = store;
            }
        }
        List<Menu> menus = menuRepository.findAll();

        // 사장님 화면에 상태별 주문이 보이고, 결제, 취소, 수락, 배달 출발을 바로 해 볼 수 있게 한다
        DeliveryAddress address = new DeliveryAddress("06236", "서울 강남구 테헤란로 123", "데모빌딩 4층");
        placeOrder(customer, chicken, address, menus, Map.of("후라이드치킨", 1, "콜라 1.25L", 2),
                OrderStatus.DELIVERY_COMPLETED, now.minusMinutes(90));
        placeOrder(customer, snack, address, menus, Map.of("떡볶이", 2, "김밥", 1),
                OrderStatus.COOKING, now.minusMinutes(25));
        placeOrder(customer, chicken, address, menus, Map.of("양념치킨", 1),
                OrderStatus.PAYMENT_COMPLETED, now.minusMinutes(5));
        placeOrder(customer, snack, address, menus, Map.of("순대", 1),
                OrderStatus.ORDER_REQUEST, now);
    }

    // 이미 집계된 날짜에 주문을 더하면 정산되지 않으므로 데모 매장이 생기기 전 날짜를 고른다
    List<LocalDate> seedHistory() {
        LocalDateTime now = LocalDateTime.now(clock);
        User owner = userRepository.findByUsername(properties.ownerUsername()).orElseThrow();
        User customer = userRepository.findByUsername(properties.customerUsername()).orElseThrow();

        // 비밀번호가 없어 방문자가 이 계정으로 로그인할 수 없다
        User applicant = userRepository.save(new User(properties.applicantUsername(), null, Role.CUSTOMER));
        ownerApplicationRepository.save(new OwnerApplication(applicant, "데모 떡집", now.minusHours(2)));

        List<Store> stores = storeRepository.findAllByOwnerId(owner.getId());
        Store chicken = stores.stream().filter(s -> s.getName().equals("데모 치킨")).findFirst().orElseThrow();
        Store snack = stores.stream().filter(s -> s.getName().equals("데모 분식")).findFirst().orElseThrow();
        List<Menu> menus = menuRepository.findAll().stream()
                .filter(m -> m.getStore() == chicken || m.getStore() == snack)
                .toList();

        LocalDate firstStoreDate = stores.stream()
                .map(store -> store.getCreatedAt().toLocalDate())
                .min(LocalDate::compareTo).orElseThrow();
        LocalDate last = SettlementPeriod.lastConfirmedDate(now);
        if (!last.isBefore(firstStoreDate)) {
            last = firstStoreDate.minusDays(1);
        }
        List<LocalDate> dates = List.of(last.minusDays(2), last.minusDays(1), last);

        DeliveryAddress address = new DeliveryAddress("06236", "서울 강남구 테헤란로 123", "데모빌딩 4층");
        for (LocalDate date : dates) {
            placeOrder(customer, chicken, address, menus, Map.of("후라이드치킨", 1, "콜라 1.25L", 1),
                    OrderStatus.DELIVERY_COMPLETED, date.atTime(LocalTime.of(12, 10)));
            placeOrder(customer, chicken, address, menus, Map.of("양념치킨", 2),
                    OrderStatus.DELIVERY_COMPLETED, date.atTime(LocalTime.of(19, 30)));
            placeOrder(customer, snack, address, menus, Map.of("떡볶이", 1, "순대", 1, "김밥", 2),
                    OrderStatus.DELIVERY_COMPLETED, date.atTime(LocalTime.of(13, 0)));
        }
        return dates;
    }

    // 가장 오래된 날은 지급, 다음 날은 확정, 마지막 날은 대기로 둬 관리자가 직접 해 볼 수 있게 한다
    private void settleHistory(List<LocalDate> dates) {
        User admin = userRepository.findByUsername(properties.adminUsername()).orElseThrow();
        User owner = userRepository.findByUsername(properties.ownerUsername()).orElseThrow();
        List<Long> storeIds = storeRepository.findIdsByOwnerId(owner.getId());
        for (LocalDate date : dates) {
            for (Long storeId : storeIds) {
                settlementAggregationService.reaggregate(date, storeId, admin);
            }
        }

        LocalDateTime now = LocalDateTime.now(clock);
        transactionTemplate.executeWithoutResult(status -> {
            for (Long storeId : storeIds) {
                settlementRepository.findByStoreIdAndSettlementDate(storeId, dates.get(0))
                        .ifPresent(settlement -> {
                            confirm(settlement, admin, now.minusMinutes(30));
                            settlement.markPaid(now.minusMinutes(20));
                            settlementStatusHistoryRepository.save(SettlementStatusHistory.paid(settlement, admin));
                        });
                settlementRepository.findByStoreIdAndSettlementDate(storeId, dates.get(1))
                        .ifPresent(settlement -> confirm(settlement, admin, now.minusMinutes(10)));
            }
        });
        log.info("데모 정산 생성 완료 dates={}, storeIds={}", dates, storeIds);
    }

    // 한 서버 안에서 초기화가 겹치지 않도록 synchronized를 건다. 무료 배포는 서버가 1대다
    public synchronized void reset() {
        if (!userRepository.existsByUsername(properties.ownerUsername())) {
            run(null); // 기본 데이터가 없으면 처음부터 만든다
            return;
        }
        transactionTemplate.executeWithoutResult(status -> {
            purge();
            User owner = userRepository.findByUsername(properties.ownerUsername()).orElseThrow();
            User customer = userRepository.findByUsername(properties.customerUsername()).orElseThrow();
            seedStores(owner, customer, LocalDateTime.now(clock));
        });
        List<LocalDate> dates = inTransaction("정산용 주문", this::seedHistory);
        if (dates != null) {
            settleHistory(dates);
        }
        log.info("데모 데이터 초기화 완료");
    }

    // FK 역순으로 지운다. 데모 고객이 다른 방문자 매장에 한 주문은 그 매장 정산에 들어가 있을 수 있어 남긴다
    private void purge() {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("owner", properties.ownerUsername())
                .addValue("applicant", properties.applicantUsername());
        String stores = "SELECT s.id FROM stores s JOIN users u ON u.id = s.owner_id WHERE u.username = :owner";
        String orders = "SELECT o.id FROM orders o WHERE o.store_id IN (" + stores + ")";
        String payments = "SELECT p.id FROM payments p WHERE p.order_id IN (" + orders + ")";
        String settlements = "SELECT st.id FROM settlements st WHERE st.store_id IN (" + stores + ")";
        String applicant = "SELECT u.id FROM users u WHERE u.username = :applicant";
        List<String> statements = List.of(
                "DELETE FROM settlement_carryovers WHERE from_settlement_id IN (" + settlements + ")"
                        + " OR to_settlement_id IN (" + settlements + ")",
                "DELETE FROM settlement_refunds WHERE settlement_id IN (" + settlements + ")"
                        + " OR payment_id IN (" + payments + ")",
                "DELETE FROM settlement_status_histories WHERE settlement_id IN (" + settlements + ")",
                "DELETE FROM settlement_aggregation_failures WHERE store_id IN (" + stores + ")",
                "DELETE FROM settlements WHERE id IN (" + settlements + ")",
                "DELETE FROM pg_cancel_requests WHERE payment_id IN (" + payments + ")",
                "DELETE FROM payment_idempotency_keys WHERE payment_id IN (" + payments + ")",
                "DELETE FROM payment_refunds WHERE payment_id IN (" + payments + ")",
                "DELETE FROM payments WHERE id IN (" + payments + ")",
                "DELETE FROM payment_attempts WHERE order_id IN (" + orders + ")",
                "DELETE FROM notifications WHERE order_id IN (" + orders + ")", // FK는 없지만 사라진 주문의 알림이 남지 않게 한다
                "DELETE FROM orders WHERE id IN (" + orders + ")", // order_items는 함께 지워진다
                "DELETE FROM menus WHERE store_id IN (" + stores + ")",
                "DELETE FROM store_fee_rate_histories WHERE store_id IN (" + stores + ")",
                "DELETE FROM stores WHERE id IN (" + stores + ")",
                // 신청자는 로그인할 수 없어 토큰이 없다
                "DELETE FROM owner_applications WHERE user_id IN (" + applicant + ")",
                "DELETE FROM users WHERE id IN (" + applicant + ")");
        for (String sql : statements) {
            jdbcTemplate.update(sql, params);
        }
    }

    private void confirm(Settlement settlement, User admin, LocalDateTime confirmedAt) {
        if (settlement.getStatus() == SettlementStatus.PENDING) {
            settlement.confirm(confirmedAt);
            settlementStatusHistoryRepository.save(SettlementStatusHistory.confirmed(settlement, admin));
        }
    }

    // at은 결제 시각이고, 결제 전 주문이면 주문 시각
    private void placeOrder(User customer, Store store, DeliveryAddress address, List<Menu> menus,
                            Map<String, Integer> items, OrderStatus target, LocalDateTime at) {
        Order order = new Order(customer, store, address, "데모 주문입니다", OrderStatus.ORDER_REQUEST);
        items.forEach((name, quantity) -> order.addItem(menus.stream()
                .filter(m -> m.getName().equals(name) && m.getStore() == store)
                .findFirst()
                .orElseThrow(), quantity));
        orderRepository.saveAndFlush(order);
        // created_at은 저장한 시각으로 채워져 지난 주문이 결제보다 늦게 주문된 것처럼 보인다. 그래서 SQL로 맞춘다
        LocalDateTime orderedAt = target == OrderStatus.ORDER_REQUEST ? at : at.minusMinutes(2);
        jdbcTemplate.update("UPDATE orders SET created_at = :orderedAt, updated_at = :orderedAt WHERE id = :id",
                new MapSqlParameterSource().addValue("orderedAt", orderedAt).addValue("id", order.getId()));
        if (target == OrderStatus.ORDER_REQUEST) {
            return;
        }

        order.pay();
        paymentRepository.save(new Payment(order, order.getTotalPrice(),
                store.effectiveFeeRate(feeProperties.rate()), PaymentMethod.CARD, at));
        if (target == OrderStatus.PAYMENT_COMPLETED) {
            return;
        }
        order.accept();
        order.startCooking();
        if (target == OrderStatus.COOKING) {
            return;
        }
        order.startDelivery();
        order.complete(at.plusMinutes(40));
    }

    private record MenuSeed(String name, long price, String description) {
    }
}
