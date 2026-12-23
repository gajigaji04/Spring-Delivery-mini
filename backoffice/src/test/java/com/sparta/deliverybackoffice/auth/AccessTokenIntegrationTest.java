package com.sparta.deliverybackoffice.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.sparta.deliverybackoffice.support.IntegrationTestSupport;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@Import(AccessTokenIntegrationTest.ProbeController.class)
class AccessTokenIntegrationTest extends IntegrationTestSupport {

    // 기존 앱의 JwtProvider.createToken("bo_admin", ADMIN)을 테스트 키로 실제 실행해 얻은 토큰 (2026-12-23 발급, 만료 약 100년)
    // 기존 앱의 토큰 형식이 바뀌면 같은 방법으로 다시 만들어야 함
    private static final String TOKEN_ISSUED_BY_MAIN_APP = "eyJhbGciOiJIUzI1NiJ9"
            + ".eyJzdWIiOiJib19hZG1pbiIsInJvbGUiOiJBRE1JTiIsImlhdCI6MTc5ODAwNTU4MiwiZXhwIjo0OTUxNjA1NTgyfQ"
            + ".by2_1NXY_r360PNBRnmSTPFRrvhNNjQ_h9AiiOkL-pU";

    private static final String OTHER_SECRET = "b3RoZXItdGVzdC1vbmx5LXNpZ25pbmcta2V5LW5vdC1hLXNlY3JldA==";

    // 아직 실제 API가 없어 테스트에서만 쓰는 경로
    @TestConfiguration
    @RestController
    static class ProbeController {
        @GetMapping("/api/backoffice/probe")
        Map<String, String> probe(Authentication authentication) {
            return Map.of("username", authentication.getName());
        }
    }

    @Autowired TestRestTemplate restTemplate;

    @BeforeEach
    void setUp() throws Exception {
        execute("INSERT INTO users (username, password, role, created_at, updated_at) VALUES "
                + "('bo_admin', 'x', 'ADMIN', now(), now()), ('bo_customer', 'x', 'CUSTOMER', now(), now())");
    }

    @AfterEach
    void tearDown() throws Exception {
        execute("DELETE FROM users WHERE username IN ('bo_admin', 'bo_customer')");
    }

    @Test
    void 기존_앱이_발급한_관리자_토큰으로_접근한다() {
        ResponseEntity<JsonNode> response = call(TOKEN_ISSUED_BY_MAIN_APP);

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody().get("username").asText()).isEqualTo("bo_admin");
    }

    @Test
    void 토큰이_없으면_401이고_code는_없다() {
        assertError(call(null), 401, null);
    }

    @Test
    void 만료된_토큰은_401_TOKEN_EXPIRED() {
        assertError(call(token("bo_admin", "ADMIN", TEST_JWT_SECRET, Duration.ofMinutes(-1))), 401, "TOKEN_EXPIRED");
    }

    @Test
    void 다른_키로_서명한_토큰은_401_TOKEN_INVALID() {
        assertError(call(token("bo_admin", "ADMIN", OTHER_SECRET, Duration.ofMinutes(15))), 401, "TOKEN_INVALID");
    }

    @Test
    void 서명이_없는_토큰은_401_TOKEN_INVALID() {
        String unsigned = Jwts.builder().subject("bo_admin").claim("role", "ADMIN").compact();
        assertError(call(unsigned), 401, "TOKEN_INVALID");
    }

    @Test
    void 삭제된_회원의_토큰은_401_TOKEN_INVALID() {
        assertError(call(token("bo_deleted", "ADMIN", TEST_JWT_SECRET, Duration.ofMinutes(15))), 401, "TOKEN_INVALID");
    }

    @Test
    void 토큰이_ADMIN이어도_DB_역할이_고객이면_403() {
        assertError(call(token("bo_customer", "ADMIN", TEST_JWT_SECRET, Duration.ofMinutes(15))), 403, null);
    }

    private ResponseEntity<JsonNode> call(String token) {
        HttpHeaders headers = new HttpHeaders();
        if (token != null) {
            headers.setBearerAuth(token);
        }
        return restTemplate.exchange("/api/backoffice/probe", HttpMethod.GET, new HttpEntity<>(headers), JsonNode.class);
    }

    private void assertError(ResponseEntity<JsonNode> response, int status, String code) {
        assertThat(response.getStatusCode().value()).isEqualTo(status);
        assertThat(response.getBody().get("status").asInt()).isEqualTo(status);
        assertThat(response.getBody().get("path").asText()).isEqualTo("/api/backoffice/probe");
        assertThat(response.getBody().get("code").asText(null)).isEqualTo(code);
    }

    private String token(String username, String role, String secret, Duration ttl) {
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(username)
                .claim("role", role)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(ttl)))
                .signWith(Keys.hmacShaKeyFor(Decoders.BASE64.decode(secret)))
                .compact();
    }
}
