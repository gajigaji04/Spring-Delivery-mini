package com.sparta.springdeliverymini;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

// 통합 테스트용 PostgreSQL과 Redis. 접속 정보가 자동으로 연결되므로 Docker만 있으면 된다.
// 설정이 같은 테스트 클래스끼리는 컨텍스트와 컨테이너를 함께 쓴다
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    // 운영과 같은 PostgreSQL 18 사용 (README 기술 스택 기준)
    @Bean
    @ServiceConnection
    PostgreSQLContainer postgresContainer() {
        return new PostgreSQLContainer(DockerImageName.parse("postgres:18"));
    }

    // 전용 모듈이 없어 GenericContainer를 쓴다
    @Bean
    @ServiceConnection(name = "redis")
    GenericContainer<?> redisContainer() {
        return new GenericContainer<>(DockerImageName.parse("redis:8.2")).withExposedPorts(6379);
    }
}
