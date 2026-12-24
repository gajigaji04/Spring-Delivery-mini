package com.sparta.springdeliverymini.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

// owner-stream.*
//
// timeout: 다시 연결할 때 역할과 매장 소유권을 확인하도록 Access Token 만료(15분)보다 짧게 둔다.
// heartbeat: 프록시가 유휴 연결을 끊지 않게 하고, 이미 끊긴 연결을 찾는다.
// max-connections-per-user: 넘으면 새 연결을 거절하지 않고 가장 오래된 연결을 닫는다. 새로고침 직후에는 이전 연결이 남아 있을 수 있다.
// send-queue-capacity: 가득 차면 알림을 버린다. 화면은 다시 조회해 따라잡는다.
@ConfigurationProperties(prefix = "owner-stream")
public record OwnerStreamProperties(Duration timeout, Duration heartbeat, int maxConnectionsPerUser,
                                    int sendQueueCapacity) {

    public OwnerStreamProperties {
        requirePositive("timeout", timeout);
        requirePositive("heartbeat", heartbeat);
        if (heartbeat.compareTo(timeout) >= 0) {
            throw new IllegalArgumentException("owner-stream.heartbeat는 timeout보다 짧아야 합니다.");
        }
        if (maxConnectionsPerUser < 1 || sendQueueCapacity < 1) {
            throw new IllegalArgumentException(
                    "owner-stream.max-connections-per-user, send-queue-capacity는 1 이상이어야 합니다.");
        }
    }

    private static void requirePositive(String name, Duration value) {
        if (value == null || value.isNegative() || value.isZero()) {
            throw new IllegalArgumentException("owner-stream." + name + "는 0보다 커야 합니다: " + value);
        }
    }
}
