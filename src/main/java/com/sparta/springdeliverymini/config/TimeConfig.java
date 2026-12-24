package com.sparta.springdeliverymini.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.ZoneId;

// 시각을 시간대 없이 LocalDateTime으로 저장하므로 기준 시간대를 Asia/Seoul로 고정한다.
// 현재 시각은 Clock에서 얻어 테스트에서 고정할 수 있게 한다
@Configuration
public class TimeConfig {

    // @Scheduled의 zone에는 문자열 상수만 쓸 수 있다
    public static final String ZONE_ID = "Asia/Seoul";
    public static final ZoneId ZONE = ZoneId.of(ZONE_ID);

    @Bean
    public Clock clock() {
        return Clock.system(ZONE);
    }
}
