package com.sparta.springdeliverymini.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;

import java.net.URI;
import java.time.Duration;

// toss.payments.*
//
// mode: real이면 토스 테스트 서버, fake면 접속하지 않는 가짜 PG. prod 프로필에서는 fake를 쓸 수 없다.
// client-key, secret-key: 환경변수로만 받는다. 실제 돈이 오가지 않도록 테스트 키만 허용한다.
// 둘 다 없으면 토스 결제를 끄고, 하나만 있으면 결제창만 열리고 승인이 실패하므로 기동을 막는다.
// confirm-timeout, query-timeout: 합이 결제 멱등성의 processing-ttl(1분)보다 짧아야 한다.
@ConfigurationProperties(prefix = "toss.payments")
public record TossPaymentsProperties(String clientKey, String secretKey, URI baseUrl, Duration connectTimeout,
                                     Duration confirmTimeout, Duration queryTimeout, Duration cancelTimeout,
                                     Cancel cancel, Mode mode) {

    public enum Mode { REAL, FAKE }

    private static final String TEST_CLIENT_KEY_PREFIX = "test_ck_";
    private static final String TEST_SECRET_KEY_PREFIX = "test_sk_";

    public TossPaymentsProperties {
        if (mode == null) {
            mode = Mode.REAL;
        }
        clientKey = StringUtils.hasText(clientKey) ? clientKey.trim() : null;
        secretKey = StringUtils.hasText(secretKey) ? secretKey.trim() : null;
        if ((clientKey == null) != (secretKey == null)) {
            throw new IllegalArgumentException(
                    "TOSS_CLIENT_KEY와 TOSS_SECRET_KEY는 함께 설정해야 합니다. (값은 보안상 출력하지 않음)");
        }
        if (clientKey != null && !clientKey.startsWith(TEST_CLIENT_KEY_PREFIX)) {
            throw new IllegalArgumentException("TOSS_CLIENT_KEY는 테스트 키(test_ck_)만 사용할 수 있습니다.");
        }
        if (secretKey != null && !secretKey.startsWith(TEST_SECRET_KEY_PREFIX)) {
            throw new IllegalArgumentException("TOSS_SECRET_KEY는 테스트 키(test_sk_)만 사용할 수 있습니다.");
        }
        if (baseUrl == null) {
            baseUrl = URI.create("https://api.tosspayments.com");
        }
        if (baseUrl.getHost() == null
                || !("https".equalsIgnoreCase(baseUrl.getScheme()) || "http".equalsIgnoreCase(baseUrl.getScheme()))) {
            throw new IllegalArgumentException("toss.payments.base-url은 http(s) 절대 주소여야 합니다: " + baseUrl);
        }
        requirePositive("connect-timeout", connectTimeout);
        requirePositive("confirm-timeout", confirmTimeout);
        requirePositive("query-timeout", queryTimeout);
        requirePositive("cancel-timeout", cancelTimeout);
        if (cancel == null) {
            throw new IllegalArgumentException("toss.payments.cancel 설정이 필요합니다.");
        }
        // 취소가 끝나기 전에 임대가 만료되면 다른 작업자가 같은 행을 가져간다
        if (cancel.lease().compareTo(connectTimeout.plus(cancelTimeout)) <= 0) {
            throw new IllegalArgumentException(
                    "toss.payments.cancel.lease는 connect-timeout + cancel-timeout보다 길어야 합니다.");
        }
    }

    // fake는 키 없이도 켜진다
    public boolean enabled() {
        return mode == Mode.FAKE || clientKey != null;
    }

    // enabled가 false여도 커밋 직후 1회 시도는 한다.
    // 간격은 10초부터 두 배씩 늘려 최대 10분, max-attempts번 실패하면 FAILED로 끝낸다.
    // lease는 가져간 행을 다른 작업자가 가져가지 못하는 시간이다.
    public record Cancel(boolean enabled, Duration fixedDelay, int batchSize, int maxAttempts,
                         Duration initialBackoff, Duration maxBackoff, Duration lease) {

        public Cancel {
            requirePositive("cancel.fixed-delay", fixedDelay);
            requirePositive("cancel.initial-backoff", initialBackoff);
            requirePositive("cancel.max-backoff", maxBackoff);
            requirePositive("cancel.lease", lease);
            if (batchSize < 1 || maxAttempts < 1) {
                throw new IllegalArgumentException("toss.payments.cancel.batch-size, max-attempts는 1 이상이어야 합니다.");
            }
        }

        public Duration backoff(int failedAttempts) {
            int exponent = Math.max(0, Math.min(failedAttempts - 1, 20));
            Duration delay = initialBackoff.multipliedBy(1L << exponent);
            return delay.compareTo(maxBackoff) > 0 ? maxBackoff : delay;
        }
    }

    private static void requirePositive(String name, Duration value) {
        if (value == null || value.isNegative() || value.isZero()) {
            throw new IllegalArgumentException("toss.payments." + name + "는 0보다 커야 합니다: " + value);
        }
    }

    // 로그에 찍혀도 시크릿 키가 남지 않게 한다
    @Override
    public String toString() {
        return "TossPaymentsProperties[mode=" + mode + ", clientKey=" + clientKey
                + ", secretKey=" + (secretKey == null ? "(없음)" : "******")
                + ", baseUrl=" + baseUrl + ", connectTimeout=" + connectTimeout
                + ", confirmTimeout=" + confirmTimeout + ", queryTimeout=" + queryTimeout
                + ", cancelTimeout=" + cancelTimeout + ", cancel=" + cancel + "]";
    }
}
