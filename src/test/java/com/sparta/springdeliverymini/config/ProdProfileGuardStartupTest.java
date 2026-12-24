package com.sparta.springdeliverymini.config;

import com.sparta.springdeliverymini.SpringDeliveryMiniApplication;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// 빈으로 등록했을 때는 DataSource가 먼저 실패해 빠진 변수 목록이 나오지 않았다.
// 그래서 DB 없이 띄워도 이 점검의 메시지로 실패해야 한다
class ProdProfileGuardStartupTest {

    private SpringApplication application() {
        SpringApplication application = new SpringApplication(SpringDeliveryMiniApplication.class);
        application.setWebApplicationType(WebApplicationType.NONE);
        return application;
    }

    @Test
    void DB_URL이_없으면_DataSource보다_먼저_빠진_변수_목록으로_기동이_실패한다() {
        // 명령행 인자는 설정 파일보다 우선한다
        assertThatThrownBy(() -> application().run(
                "--spring.profiles.active=test,prod",
                "--DB_URL=",
                "--DB_USERNAME=guard-check-only",
                "--DB_PASSWORD=guard-check-only",
                "--JWT_SECRET=guard-check-only",
                "--REDIS_HOST=localhost",
                "--KAFKA_BOOTSTRAP_SERVERS=",
                "--CORS_ALLOWED_ORIGINS=https://app.example.com"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("필수 환경변수가 없습니다: DB_URL, KAFKA_BOOTSTRAP_SERVERS")
                .hasMessageNotContaining("guard-check-only");
    }

    @Test
    void prod가_아닌_프로필에서는_검사하지_않는다() {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles("test");

        assertThatCode(() -> new ProdProfileGuard().postProcessEnvironment(environment, application()))
                .doesNotThrowAnyException();

        environment.setActiveProfiles("test", "prod");
        assertThatThrownBy(() -> new ProdProfileGuard().postProcessEnvironment(environment, application()))
                .hasMessageContaining("필수 환경변수가 없습니다");
    }
}
