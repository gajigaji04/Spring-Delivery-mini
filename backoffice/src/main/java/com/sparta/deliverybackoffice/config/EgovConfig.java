package com.sparta.deliverybackoffice.config;

import org.egovframe.rte.fdl.cmmn.trace.LeaveaTrace;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

// EgovAbstractServiceImpl이 이름으로 주입받는 빈 — 없으면 서비스 빈 생성이 실패
// (함께 필요한 messageSource는 Spring이 기본으로 등록)
@Configuration
public class EgovConfig {

    @Bean(name = "leaveaTrace")
    public LeaveaTrace leaveaTrace() {
        return new LeaveaTrace();
    }
}
