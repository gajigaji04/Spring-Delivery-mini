package com.sparta.deliverybackoffice.schema;

import com.sparta.deliverybackoffice.support.IntegrationTestSupport;
import org.egovframe.rte.fdl.cmmn.exception.EgovBizException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootVersion;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.core.SpringVersion;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// P0 호환성 검증 — eGovFrame 5.0.2 + MyBatis가 기존 앱의 실제 스키마(PostgreSQL 18)에서 동작하는지 확인
class EgovCompatibilityIntegrationTest extends IntegrationTestSupport {

    @Autowired SchemaMapper schemaMapper;
    @Autowired SchemaService schemaService;
    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired TestRestTemplate restTemplate;

    @Test
    void eGovFrame이_정한_버전_조합으로_기동하고_DB까지_정상이다() {
        assertThat(SpringBootVersion.getVersion()).isEqualTo("3.5.6");
        assertThat(SpringVersion.getVersion()).isEqualTo("6.2.11");
        assertThat(jdbcTemplate.queryForObject("SHOW server_version", String.class)).startsWith("18");
        assertThat(restTemplate.getForEntity("/actuator/health", String.class).getStatusCode().value()).isEqualTo(200);
    }

    @Test
    void EgovMapper로_XML_조회를_실행한다() {
        assertThat(Integer.parseInt(schemaMapper.findCurrentVersion())).isGreaterThanOrEqualTo(25);
    }

    @Test
    void 동적_SQL이_실제_주문_테이블에서_실행된다() {
        assertThat(schemaMapper.countOrdersByStatus(List.of())).isEmpty();
        assertThat(schemaMapper.countOrdersByStatus(List.of("PAYMENT_COMPLETED", "ORDER_ACCEPTED"))).isEmpty();
    }

    @Test
    void 스키마_버전이_낮으면_eGovFrame_업무_예외와_한글_메시지로_알린다() {
        assertThatCode(() -> schemaService.requireVersion(25)).doesNotThrowAnyException();
        assertThatThrownBy(() -> schemaService.requireVersion(9999))
                .isInstanceOf(EgovBizException.class)
                .hasMessageContaining("DB 스키마 버전이 낮습니다");
    }

    @Test
    void 이_모듈의_DB_계정은_공통코드_외의_데이터를_바꾸거나_민감한_컬럼을_읽을_수_없다() {
        for (String sql : List.of(
                "DELETE FROM orders",
                "UPDATE payments SET amount = 0",
                "UPDATE settlements SET status = 'PAID'",
                "UPDATE users SET role = 'ADMIN'",
                "SELECT password FROM users",
                "SELECT email FROM users",
                "SELECT delivery_address FROM orders",
                "SELECT pg_payment_key FROM payments",
                "DELETE FROM common_codes",
                "UPDATE common_codes SET code = 'OTHER'")) {
            assertThatThrownBy(() -> jdbcTemplate.execute(sql))
                    .as(sql)
                    .isInstanceOf(DataAccessException.class)
                    .rootCause().hasMessageContaining("permission denied");
        }
    }
}
