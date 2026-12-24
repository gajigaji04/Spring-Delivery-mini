package com.sparta.springdeliverymini;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

// Kafka가 필요한 테스트만 이 컨테이너를 띄우도록 TestcontainersConfiguration과 나눴다.
// test 프로필은 토픽 생성과 Consumer를 끄므로 Kafka 테스트 클래스에서 다시 켠다
@TestConfiguration(proxyBeanMethods = false)
public class KafkaTestcontainersConfiguration {

    @Bean
    @ServiceConnection
    KafkaContainer kafkaContainer() {
        return new KafkaContainer(DockerImageName.parse("apache/kafka:4.2.2"));
    }
}
