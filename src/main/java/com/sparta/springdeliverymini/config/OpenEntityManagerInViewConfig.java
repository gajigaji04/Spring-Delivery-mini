package com.sparta.springdeliverymini.config;

import jakarta.persistence.EntityManagerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Configuration;
import org.springframework.orm.jpa.support.OpenEntityManagerInViewInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

// open-in-view를 쓰되 응답이 오래 걸리는 경로만 뺀다.
// 기본 설정은 요청이 끝날 때까지 DB 커넥션을 쥐므로, SSE 연결이나 토스 응답 대기가 몰리면 풀이 바닥난다.
// 서비스에서 REQUIRES_NEW를 써도 같은 EntityManager를 쓰기 때문에 피할 수 없다.
// 제외한 경로의 컨트롤러에서는 지연 로딩을 쓸 수 없다.
@Configuration
public class OpenEntityManagerInViewConfig implements WebMvcConfigurer {

    static final String[] LONG_LIVED_PATHS = {"/api/owner/order-events", "/api/payments/toss/confirm"};

    private final ObjectProvider<EntityManagerFactory> entityManagerFactory;

    public OpenEntityManagerInViewConfig(ObjectProvider<EntityManagerFactory> entityManagerFactory) {
        this.entityManagerFactory = entityManagerFactory;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // @WebMvcTest처럼 JPA 없이 웹 계층만 띄우는 경우에는 등록하지 않는다
        EntityManagerFactory emf = entityManagerFactory.getIfAvailable();
        if (emf == null) {
            return;
        }
        OpenEntityManagerInViewInterceptor interceptor = new OpenEntityManagerInViewInterceptor();
        interceptor.setEntityManagerFactory(emf);
        registry.addWebRequestInterceptor(interceptor).excludePathPatterns(LONG_LIVED_PATHS);
    }
}
