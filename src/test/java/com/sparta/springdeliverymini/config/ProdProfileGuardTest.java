package com.sparta.springdeliverymini.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProdProfileGuardTest {

    private MockEnvironment completeEnvironment() {
        MockEnvironment environment = new MockEnvironment();
        ProdProfileGuard.REQUIRED_ENV.forEach(name -> environment.setProperty(name, "secret-value-" + name));
        environment.setProperty("springdoc.api-docs.enabled", "false");
        environment.setProperty("springdoc.swagger-ui.enabled", "false");
        environment.setProperty("spring.flyway.baseline-on-migrate", "false");
        return environment;
    }

    @Test
    void 필수_환경변수가_모두_있고_API_문서가_꺼져_있으면_통과한다() {
        assertThatCode(() -> ProdProfileGuard.check(completeEnvironment())).doesNotThrowAnyException();
    }

    @Test
    void 필수_환경변수가_없거나_빈_값이면_이름만_알려주고_기동을_막는다() {
        MockEnvironment environment = new MockEnvironment();
        environment.setProperty("DB_URL", "jdbc:postgresql://db/delivery");
        environment.setProperty("DB_USERNAME", "delivery");
        environment.setProperty("DB_PASSWORD", "db-password-value");
        environment.setProperty("JWT_SECRET", "jwt-secret-value");
        environment.setProperty("REDIS_HOST", "  "); // 공백만 있어도 없는 값으로 본다
        // KAFKA_BOOTSTRAP_SERVERS가 없는 경우

        assertThatThrownBy(() -> ProdProfileGuard.check(environment))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("REDIS_HOST, KAFKA_BOOTSTRAP_SERVERS")
                // 비밀 값은 메시지에 나오지 않는다
                .hasMessageNotContaining("db-password-value")
                .hasMessageNotContaining("jwt-secret-value");
    }

    // 비어 있으면 서버는 뜨지만 브라우저 요청이 모두 403이 된다
    @Test
    void CORS_허용_출처가_없으면_기동을_막는다() {
        MockEnvironment environment = completeEnvironment();
        environment.setProperty("CORS_ALLOWED_ORIGINS", "");

        assertThatThrownBy(() -> ProdProfileGuard.check(environment))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("필수 환경변수가 없습니다: CORS_ALLOWED_ORIGINS");
    }

    @Test
    void API_문서가_켜져_있으면_기동을_막는다() {
        MockEnvironment environment = completeEnvironment();
        environment.setProperty("springdoc.swagger-ui.enabled", "true");

        assertThatThrownBy(() -> ProdProfileGuard.check(environment))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("springdoc.swagger-ui.enabled")
                .hasMessageNotContaining("springdoc.api-docs.enabled");
    }

    // application-prod.yml이 끄지만, 환경변수(SPRING_FLYWAY_BASELINE_ON_MIGRATE)로 다시 켠 경우
    @Test
    void Flyway_자동_baseline이_켜져_있으면_기동을_막는다() {
        MockEnvironment environment = completeEnvironment();
        environment.setProperty("spring.flyway.baseline-on-migrate", "true");

        assertThatThrownBy(() -> ProdProfileGuard.check(environment))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("spring.flyway.baseline-on-migrate");
    }

    // URL이 없으면 모든 알림이 FAILED로 쌓인다
    @Test
    void 알림_발송기가_slack인데_웹훅_URL이_없으면_기동을_막는다() {
        MockEnvironment environment = completeEnvironment();
        environment.setProperty("notification.sender", "Slack"); // 대소문자 무시

        assertThatThrownBy(() -> ProdProfileGuard.check(environment))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("필수 환경변수가 없습니다: SLACK_WEBHOOK_URL");
    }

    @Test
    void 소셜_로그인_키가_있는데_프론트_콜백_주소가_없으면_기동을_막고_키가_없으면_필요없다() {
        MockEnvironment kakao = completeEnvironment();
        kakao.setProperty("KAKAO_CLIENT_ID", "kakao-id");
        assertThatThrownBy(() -> ProdProfileGuard.check(kakao))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("필수 환경변수가 없습니다: SOCIAL_FRONTEND_CALLBACK_URL");

        kakao.setProperty("SOCIAL_FRONTEND_CALLBACK_URL", "https://delivery.example.com/oauth/callback");
        assertThatCode(() -> ProdProfileGuard.check(kakao)).doesNotThrowAnyException();

        assertThatCode(() -> ProdProfileGuard.check(completeEnvironment())).doesNotThrowAnyException();
    }

    @Test
    void 알림_발송기가_slack이고_웹훅_URL이_있으면_통과하고_log면_URL이_없어도_통과한다() {
        MockEnvironment slack = completeEnvironment();
        slack.setProperty("notification.sender", "slack");
        slack.setProperty("SLACK_WEBHOOK_URL", "https://hooks.slack.com/services/secret");
        assertThatCode(() -> ProdProfileGuard.check(slack)).doesNotThrowAnyException();

        MockEnvironment log = completeEnvironment();
        log.setProperty("notification.sender", "log");
        assertThatCode(() -> ProdProfileGuard.check(log)).doesNotThrowAnyException();
    }

    // log는 재설정 링크가 로그에 남으므로 운영에서 막는다
    @Test
    void 메일_발송기가_brevo인데_키가_없으면_막고_log면_막고_none이면_통과한다() {
        MockEnvironment brevo = completeEnvironment();
        brevo.setProperty("mail.sender", "brevo");
        brevo.setProperty("MAIL_FROM_ADDRESS", "noreply@example.com");
        assertThatThrownBy(() -> ProdProfileGuard.check(brevo))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("BREVO_API_KEY")
                .hasMessageContaining("PASSWORD_RESET_URL")
                .hasMessageContaining("EMAIL_VERIFICATION_URL")
                .hasMessageNotContaining("MAIL_FROM_ADDRESS");

        brevo.setProperty("BREVO_API_KEY", "key");
        brevo.setProperty("PASSWORD_RESET_URL", "https://front.example.com/password-reset");
        brevo.setProperty("EMAIL_VERIFICATION_URL", "https://front.example.com/email-verification");
        assertThatCode(() -> ProdProfileGuard.check(brevo)).doesNotThrowAnyException();

        MockEnvironment log = completeEnvironment();
        log.setProperty("mail.sender", "LOG");
        assertThatThrownBy(() -> ProdProfileGuard.check(log))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("mail.sender=log");

        assertThatCode(() -> ProdProfileGuard.check(completeEnvironment())).doesNotThrowAnyException();
    }

    @Test
    void 가짜_PG_모드면_기동을_막는다() {
        MockEnvironment environment = completeEnvironment();
        environment.setProperty("toss.payments.mode", "FAKE");

        assertThatThrownBy(() -> ProdProfileGuard.check(environment))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("toss.payments.mode=fake");
    }

    // 무료 배포(prod-free, outbox.delivery=direct)는 Kafka에 접속하지 않으므로 주소가 없어도 통과, 나머지 필수 값은 그대로 검사
    @Test
    void Kafka_직접_전달_모드면_Kafka_주소_없이_통과하고_다른_필수_값은_계속_검사한다() {
        MockEnvironment environment = completeEnvironment();
        environment.setProperty("KAFKA_BOOTSTRAP_SERVERS", "");
        environment.setProperty("outbox.delivery", "direct");
        assertThatCode(() -> ProdProfileGuard.check(environment)).doesNotThrowAnyException();

        environment.setProperty("REDIS_HOST", "");
        assertThatThrownBy(() -> ProdProfileGuard.check(environment))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("필수 환경변수가 없습니다: REDIS_HOST")
                .hasMessageNotContaining("KAFKA_BOOTSTRAP_SERVERS");
    }

    @Test
    void 기본_Kafka_전달_모드에서는_Kafka_주소가_없으면_기동을_막는다() {
        MockEnvironment environment = completeEnvironment();
        environment.setProperty("KAFKA_BOOTSTRAP_SERVERS", "");
        environment.setProperty("outbox.delivery", "kafka");

        assertThatThrownBy(() -> ProdProfileGuard.check(environment))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("필수 환경변수가 없습니다: KAFKA_BOOTSTRAP_SERVERS");
    }
}
