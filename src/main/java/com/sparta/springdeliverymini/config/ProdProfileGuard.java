package com.sparta.springdeliverymini.config;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Environment;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;

// 운영에서 잘못된 설정으로 기동하지 않도록 먼저 확인한다.
//
// - Redis와 Kafka는 처음 쓸 때 접속하므로 주소가 빠져도 서버는 뜨고 결제가 뒤늦게 실패한다.
// - CORS 출처가 비어 있으면 서버는 뜨지만 브라우저 요청이 모두 403이 된다.
// - API 문서, Flyway 자동 baseline, 로그 메일 발송, 가짜 PG는 켜져 있으면 막는다.
// - Slack, 소셜 로그인, Brevo를 쓰면 필요한 값이 있는지 확인한다.
//
// 빈으로 만들면 DataSource가 먼저 실패해 빠진 변수 목록이 나오지 않을 수 있어 EnvironmentPostProcessor를 쓴다.
// 오류 메시지에는 변수 이름만 넣고 값은 넣지 않는다.
public class ProdProfileGuard implements EnvironmentPostProcessor, Ordered {

    static final String KAFKA_BOOTSTRAP_SERVERS = "KAFKA_BOOTSTRAP_SERVERS";

    static final List<String> REQUIRED_ENV = List.of(
            "DB_URL", "DB_USERNAME", "DB_PASSWORD", "JWT_SECRET", "REDIS_HOST", KAFKA_BOOTSTRAP_SERVERS,
            "CORS_ALLOWED_ORIGINS");

    static final String SLACK_WEBHOOK_URL = "SLACK_WEBHOOK_URL";

    static final String SOCIAL_FRONTEND_CALLBACK_URL = "SOCIAL_FRONTEND_CALLBACK_URL";
    static final List<String> SOCIAL_CLIENT_IDS = List.of("KAKAO_CLIENT_ID", "GOOGLE_CLIENT_ID");

    static final List<String> BREVO_REQUIRED_ENV = List.of(
            "BREVO_API_KEY", "MAIL_FROM_ADDRESS", "PASSWORD_RESET_URL", "EMAIL_VERIFICATION_URL");

    // 자동 baseline이 켜져 있으면 잘못된 DB에 붙었을 때 V1을 적용한 것으로 기록하고 진행한다
    static final List<String> MUST_BE_DISABLED = List.of(
            "springdoc.api-docs.enabled", "springdoc.swagger-ui.enabled", "spring.flyway.baseline-on-migrate");

    // 설정 파일과 프로필이 반영된 뒤에 실행되어야 한다
    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        if (environment.matchesProfiles("prod")) {
            check(environment);
        }
    }

    static void check(Environment environment) {
        List<String> problems = new ArrayList<>();

        // Kafka 없이 직접 전달하면 Kafka 주소는 필요 없다
        boolean directDelivery = usesDirectDelivery(environment);
        List<String> missing = new ArrayList<>(REQUIRED_ENV.stream()
                .filter(name -> !(directDelivery && KAFKA_BOOTSTRAP_SERVERS.equals(name)))
                .filter(name -> !StringUtils.hasText(environment.getProperty(name)))
                .toList());
        if (usesSlackSender(environment) && !StringUtils.hasText(environment.getProperty(SLACK_WEBHOOK_URL))) {
            missing.add(SLACK_WEBHOOK_URL);
        }
        // 기본값(localhost)으로 보내지 않게 한다
        if (usesSocialLogin(environment) && !StringUtils.hasText(environment.getProperty(SOCIAL_FRONTEND_CALLBACK_URL))) {
            missing.add(SOCIAL_FRONTEND_CALLBACK_URL);
        }
        // 링크 주소가 기본값(localhost)이면 메일의 링크가 열리지 않는다
        String mailSender = environment.getProperty("mail.sender", "none").trim();
        if ("brevo".equalsIgnoreCase(mailSender)) {
            BREVO_REQUIRED_ENV.stream()
                    .filter(name -> !StringUtils.hasText(environment.getProperty(name)))
                    .forEach(missing::add);
        }
        if (!missing.isEmpty()) {
            problems.add("필수 환경변수가 없습니다: " + String.join(", ", missing));
        }

        List<String> enabled = MUST_BE_DISABLED.stream()
                .filter(key -> environment.getProperty(key, Boolean.class, false))
                .toList();
        if (!enabled.isEmpty()) {
            problems.add("운영 프로필에서는 비활성이어야 합니다: " + String.join(", ", enabled));
        }

        if ("log".equalsIgnoreCase(mailSender)) {
            problems.add("운영 프로필에서는 mail.sender=log를 쓸 수 없습니다 (비밀번호 재설정·이메일 인증 링크가 로그에 남음)");
        }

        // 돈을 받지 않고 결제를 승인한 것처럼 기록하게 된다
        if ("fake".equalsIgnoreCase(environment.getProperty("toss.payments.mode", "real").trim())) {
            problems.add("운영 프로필에서는 가짜 PG(toss.payments.mode=fake)를 쓸 수 없습니다");
        }

        if (!problems.isEmpty()) {
            throw new IllegalStateException("prod 프로필 설정 오류 — " + String.join(" / ", problems));
        }
    }

    private static boolean usesSocialLogin(Environment environment) {
        return SOCIAL_CLIENT_IDS.stream().anyMatch(name -> StringUtils.hasText(environment.getProperty(name)));
    }

    private static boolean usesDirectDelivery(Environment environment) {
        return "direct".equalsIgnoreCase(environment.getProperty("outbox.delivery", "kafka").trim());
    }

    // enum으로 바인딩되기 전이라 문자열로 비교한다
    private static boolean usesSlackSender(Environment environment) {
        return "slack".equalsIgnoreCase(environment.getProperty("notification.sender", "log").trim());
    }
}
