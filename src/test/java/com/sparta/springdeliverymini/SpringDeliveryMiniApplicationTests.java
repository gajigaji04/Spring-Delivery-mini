package com.sparta.springdeliverymini;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

// 컨텍스트가 뜨는지와 함께 Flyway 마이그레이션, ddl-auto: validate도 확인된다
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class SpringDeliveryMiniApplicationTests {

    @Test
    void contextLoads() {
    }

}
