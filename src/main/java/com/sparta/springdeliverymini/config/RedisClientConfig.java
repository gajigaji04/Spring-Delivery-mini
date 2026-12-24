package com.sparta.springdeliverymini.config;

import io.lettuce.core.resource.Transports;
import io.netty.resolver.dns.DnsAddressResolverGroup;
import io.netty.resolver.dns.DnsNameResolverBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.data.redis.autoconfigure.ClientResourcesBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

// Redis 주소를 조회하는 시간도 connect-timeout으로 제한한다.
// connect-timeout은 TCP 연결에만 적용된다. compose에서 redis 컨테이너가 멈추면 이름 조회에만 약 4초가 걸려 결제의 503 응답이 늦어졌다.
@Configuration
public class RedisClientConfig {

    // Lettuce가 만든 조회기가 아니라서 이 빈이 직접 닫는다. 채널 종류는 Lettuce 기본값과 같아야 한다
    @Bean(destroyMethod = "close")
    DnsAddressResolverGroup redisDnsResolverGroup(
            @Value("${spring.data.redis.connect-timeout:1s}") Duration connectTimeout) {
        return new DnsAddressResolverGroup(new DnsNameResolverBuilder()
                .datagramChannelType(Transports.datagramChannelClass())
                .queryTimeoutMillis(connectTimeout.toMillis()));
    }

    @Bean
    ClientResourcesBuilderCustomizer redisDnsTimeoutCustomizer(DnsAddressResolverGroup redisDnsResolverGroup) {
        return builder -> builder.addressResolverGroup(redisDnsResolverGroup);
    }
}
