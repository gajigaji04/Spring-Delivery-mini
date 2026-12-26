package com.sparta.springdeliverymini;

import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;

import java.io.IOException;
import java.net.ServerSocket;
import java.time.Duration;

// Spring 컨텍스트 없이 실제 Redis가 필요한 테스트용.
// Redis를 멈추는 장애 테스트가 다른 통합 테스트에 영향을 주지 않도록 컨테이너를 따로 띄운다
public final class RedisTestSupport {

    private static final GenericContainer<?> REDIS =
            new GenericContainer<>(DockerImageName.parse("redis:8.2")).withExposedPorts(6379);

    private static boolean paused;

    private RedisTestSupport() {
    }

    private static synchronized GenericContainer<?> redis() {
        if (!REDIS.isRunning()) {
            REDIS.start();
        }
        return REDIS;
    }

    // 부를 때마다 새로 연결하므로 서로 다른 인스턴스를 흉내 낼 때도 쓴다
    public static StringRedisTemplate template(Duration commandTimeout) {
        return template(redis().getHost(), redis().getMappedPort(6379), commandTimeout, true);
    }

    // 아무도 듣지 않는 포트라 연결에 실패한다
    public static StringRedisTemplate unreachableTemplate() {
        int port;
        try (ServerSocket socket = new ServerSocket(0)) {
            port = socket.getLocalPort();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return template("localhost", port, Duration.ofMillis(500), false);
    }

    // Redis를 멈춰 타임아웃을 재현한다. 멈춘 동안 보낸 명령은 풀린 뒤에 실행된다.
    // 시간을 정해 멈추면(CLIENT PAUSE) PC가 바쁠 때 테스트가 명령을 보내기도 전에 풀리므로, resume()을 부를 때까지 멈춘다
    public static synchronized void pause() {
        REDIS.getDockerClient().pauseContainerCmd(redis().getContainerId()).exec();
        paused = true;
    }

    public static synchronized void resume() {
        if (paused) {
            REDIS.getDockerClient().unpauseContainerCmd(REDIS.getContainerId()).exec();
            paused = false;
        }
    }

    // 멈춤을 풀고 모든 키를 지운다
    public static void resetAfterPause() {
        resume();
        StringRedisTemplate admin = template(Duration.ofSeconds(30));
        admin.execute(connection -> {
            connection.serverCommands().flushAll();
            return null;
        }, true);
    }

    private static StringRedisTemplate template(String host, int port, Duration commandTimeout, boolean connectNow) {
        LettuceClientConfiguration clientConfig = LettuceClientConfiguration.builder()
                .commandTimeout(commandTimeout)
                .build();
        LettuceConnectionFactory factory = new LettuceConnectionFactory(new RedisStandaloneConfiguration(host, port), clientConfig);
        // 미리 연결해야 멈춘 뒤의 실패가 연결 실패가 아니라 명령 타임아웃이 된다
        factory.setEagerInitialization(connectNow);
        factory.afterPropertiesSet();
        factory.start();
        return new StringRedisTemplate(factory);
    }
}
