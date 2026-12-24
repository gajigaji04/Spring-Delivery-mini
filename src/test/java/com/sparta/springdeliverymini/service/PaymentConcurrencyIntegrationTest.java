package com.sparta.springdeliverymini.service;


import com.sparta.springdeliverymini.TestAddresses;
import com.sparta.springdeliverymini.TestcontainersConfiguration;
import com.sparta.springdeliverymini.dto.PaymentRequest;
import com.sparta.springdeliverymini.entity.*;
import com.sparta.springdeliverymini.exception.ApiException;
import com.sparta.springdeliverymini.exception.InvalidOrderStatusException;
import com.sparta.springdeliverymini.repository.MenuRepository;
import com.sparta.springdeliverymini.repository.OrderRepository;
import com.sparta.springdeliverymini.repository.PaymentRefundRepository;
import com.sparta.springdeliverymini.repository.PaymentRepository;
import com.sparta.springdeliverymini.repository.StoreRepository;
import com.sparta.springdeliverymini.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;

// 테스트에 @Transactional을 붙이면 데이터가 커밋되지 않아 다른 스레드에서 보이지 않는다.
// 그래서 실제로 커밋하고 @AfterEach에서 지운다
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class PaymentConcurrencyIntegrationTest {

    private static final int THREAD_COUNT = 10;

    @Autowired
    private PaymentService paymentService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private StoreRepository storeRepository;

    @Autowired
    private MenuRepository menuRepository;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private PaymentRepository paymentRepository;

    @Autowired
    private PaymentRefundRepository paymentRefundRepository;

    @AfterEach
    void tearDown() {
        // 참조하는 쪽부터 지운다
        paymentRefundRepository.deleteAllInBatch(); // payments를 참조한다
        paymentRepository.deleteAllInBatch();
        orderRepository.deleteAllInBatch();
        menuRepository.deleteAllInBatch();
        storeRepository.deleteAllInBatch();
        userRepository.deleteAllInBatch();
    }

    @Test
    void 같은_주문을_동시에_결제하면_결제는_1건만_저장되고_나머지는_409() throws Exception {
        User owner = userRepository.save(new User("owner1", "encoded-password", Role.OWNER));
        User customer = userRepository.save(new User("customer1", "encoded-password", Role.CUSTOMER));
        Store store = storeRepository.save(new Store("치킨집", owner));
        Menu menu = menuRepository.save(new Menu("후라이드 치킨", 18000, "바삭한 치킨", store));
        Order newOrder = new Order(customer, store, TestAddresses.seoul(), OrderStatus.ORDER_REQUEST);
        newOrder.addItem(menu, 2);
        Order order = orderRepository.save(newOrder);
        PaymentRequest request = new PaymentRequest(order.getId(), PaymentMethod.CARD.name());

        // 모든 스레드가 준비되면 동시에 결제한다
        ExecutorService executor = Executors.newFixedThreadPool(THREAD_COUNT);
        CountDownLatch ready = new CountDownLatch(THREAD_COUNT);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < THREAD_COUNT; i++) {
            futures.add(executor.submit(() -> {
                ready.countDown();
                start.await();
                return paymentService.pay(request, customer.getUsername());
            }));
        }
        ready.await();
        start.countDown();

        int successCount = 0;
        List<Throwable> failures = new ArrayList<>();
        for (Future<?> future : futures) {
            try {
                future.get(30, TimeUnit.SECONDS);
                successCount++;
            } catch (ExecutionException e) {
                failures.add(e.getCause());
            }
        }
        executor.shutdown();

        // 나머지는 이미 결제된 주문이거나 UNIQUE 위반이라 모두 409다
        assertThat(successCount).isEqualTo(1);
        assertThat(failures).hasSize(THREAD_COUNT - 1);
        assertThat(failures).allSatisfy(e -> assertThat(
                e instanceof InvalidOrderStatusException
                        || (e instanceof ApiException api && api.getStatus() == HttpStatus.CONFLICT)
        ).as("409로 응답되는 예외여야 함: %s", e).isTrue());

        assertThat(paymentRepository.count()).isEqualTo(1);

        // 36,000원의 5%
        Payment saved = paymentRepository.findAll().get(0);
        assertThat(saved.getFeeRate()).isEqualByComparingTo("0.05");
        assertThat(saved.getFeeAmount()).isEqualTo(1800);
        assertThat(saved.getSettlementAmount()).isEqualTo(34200);

        assertThat(orderRepository.findById(order.getId()).orElseThrow().getStatus())
                .isEqualTo(OrderStatus.PAYMENT_COMPLETED);
    }
}
