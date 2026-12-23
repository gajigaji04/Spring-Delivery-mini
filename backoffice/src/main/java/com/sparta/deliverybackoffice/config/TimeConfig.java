package com.sparta.deliverybackoffice.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.ZoneId;

// 기존 앱과 같은 기준 시각 — DB의 timestamp는 모두 Asia/Seoul 값이라 서버 시간대에 맡기지 않음
@Configuration
public class TimeConfig {

    @Bean
    public Clock clock() {
        return Clock.system(ZoneId.of("Asia/Seoul"));
    }
}
