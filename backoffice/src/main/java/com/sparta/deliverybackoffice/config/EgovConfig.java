package com.sparta.deliverybackoffice.config;

import org.egovframe.rte.fdl.cmmn.trace.LeaveaTrace;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

// EgovAbstractServiceImpl이 이름으로 주입받는 빈이라 없으면 기동하지 않는다
@Configuration
public class EgovConfig {

    @Bean(name = "leaveaTrace")
    public LeaveaTrace leaveaTrace() {
        return new LeaveaTrace();
    }
}
