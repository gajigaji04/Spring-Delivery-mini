package com.sparta.springdeliverymini;

import com.sparta.springdeliverymini.config.TimeConfig;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

import java.util.TimeZone;

@SpringBootApplication
@ConfigurationPropertiesScan
public class SpringDeliveryMiniApplication {

    public static void main(String[] args) {
        // PostgreSQL JDBC 드라이버가 JVM 시간대를 DB 세션 시간대로 쓰므로 접속하기 전에 고정한다.
        // 테스트는 main을 거치지 않아 build.gradle에서 같은 값을 준다
        TimeZone.setDefault(TimeZone.getTimeZone(TimeConfig.ZONE));
        SpringApplication.run(SpringDeliveryMiniApplication.class, args);
    }

}
