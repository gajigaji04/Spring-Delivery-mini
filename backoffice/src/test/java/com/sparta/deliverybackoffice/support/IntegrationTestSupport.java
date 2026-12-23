package com.sparta.deliverybackoffice.support;

import com.fasterxml.jackson.databind.JsonNode;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.flywaydb.core.Flyway;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;

// 통합 테스트 공통 — PostgreSQL 컨테이너와 Spring 컨텍스트를 테스트 클래스끼리 공유 (컨테이너는 JVM 종료 시 정리)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
public abstract class IntegrationTestSupport {

    // 테스트 전용 키 — "backoffice-test-only-signing-key-not-a-secret"의 Base64
    protected static final String TEST_JWT_SECRET = "YmFja29mZmljZS10ZXN0LW9ubHktc2lnbmluZy1rZXktbm90LWEtc2VjcmV0";

    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:18");

    @Autowired private TestRestTemplate http;

    static {
        POSTGRES.start();
        // 복사본을 두면 스키마가 어긋나도 모르므로, 기존 앱의 마이그레이션 파일을 그대로 적용
        Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("filesystem:../src/main/resources/db/migration")
                .load()
                .migrate();
        // 앱은 실제 실행과 같은 권한의 계정으로 접속 → 권한 파일에 빠진 것이 있으면 테스트가 실패함
        try {
            execute("CREATE ROLE delivery_backoffice LOGIN PASSWORD 'test'");
            execute(Files.readString(Path.of("db/grants.sql")));
        } catch (IOException | SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("DB_URL", POSTGRES::getJdbcUrl);
        registry.add("DB_USERNAME", () -> "delivery_backoffice");
        registry.add("DB_PASSWORD", () -> "test");
        registry.add("JWT_SECRET", () -> TEST_JWT_SECRET);
    }

    // 앱의 DB 계정은 권한이 제한돼 있어 테스트 데이터는 스키마 소유자로 넣음
    protected static void execute(String sql) throws SQLException {
        try (Connection connection = DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
             var statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    // 문자열 주소는 { }·%가 다시 해석되므로, 임의의 검색어는 인코딩을 마친 URI로 보냄
    protected JsonNode call(String username, HttpMethod method, URI uri, Object body, int expectedStatus) {
        return checked(http.exchange(uri, method, new HttpEntity<>(body, bearer(username)), JsonNode.class),
                method + " " + uri, expectedStatus);
    }

    protected JsonNode call(String username, HttpMethod method, String path, Object body, int expectedStatus) {
        return checked(exchange(username, method, path, body), method + " " + path, expectedStatus);
    }

    protected ResponseEntity<JsonNode> exchange(String username, HttpMethod method, String path, Object body) {
        return http.exchange(path, method, new HttpEntity<>(body, bearer(username)), JsonNode.class);
    }

    protected String baseUrl() {
        return http.getRootUri();
    }

    private JsonNode checked(ResponseEntity<JsonNode> response, String request, int expectedStatus) {
        assertThat(response.getStatusCode().value()).as("%s → %s", request, response.getBody())
                .isEqualTo(expectedStatus);
        return response.getBody();
    }

    private HttpHeaders bearer(String username) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(Jwts.builder().subject(username).claim("role", "ADMIN")
                .expiration(Date.from(Instant.now().plusSeconds(600)))
                .signWith(Keys.hmacShaKeyFor(Decoders.BASE64.decode(TEST_JWT_SECRET))).compact());
        return headers;
    }
}
