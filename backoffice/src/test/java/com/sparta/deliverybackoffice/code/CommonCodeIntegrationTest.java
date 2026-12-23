package com.sparta.deliverybackoffice.code;

import com.fasterxml.jackson.databind.JsonNode;
import com.sparta.deliverybackoffice.support.IntegrationTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;

class CommonCodeIntegrationTest extends IntegrationTestSupport {

    private static final String GROUPS = "/api/backoffice/code-groups";
    private static final String CODES = GROUPS + "/BO_TEST/codes";

    @Autowired JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() throws Exception {
        execute("INSERT INTO users (username, password, role, created_at, updated_at) VALUES "
                + "('code_admin', 'x', 'ADMIN', now(), now()), ('demoadmin', 'x', 'ADMIN', now(), now()), "
                + "('code_owner', 'x', 'OWNER', now(), now())");
        execute("INSERT INTO common_code_groups (group_code, name, created_at, updated_at) "
                + "VALUES ('BO_TEST', '테스트', now(), now())");
    }

    @AfterEach
    void tearDown() throws Exception {
        execute("DELETE FROM common_codes WHERE group_code LIKE 'BO\\_%'");
        execute("DELETE FROM common_code_groups WHERE group_code LIKE 'BO\\_%'");
        execute("DELETE FROM users WHERE username IN ('code_admin', 'demoadmin', 'code_owner')");
    }

    @Test
    void 마이그레이션이_넣은_주문_거절_사유를_정렬_순서대로_조회한다() {
        JsonNode codes = call("code_admin", HttpMethod.GET, GROUPS + "/ORDER_REJECT_REASON/codes", null, 200);

        assertThat(codes.findValuesAsText("code"))
                .containsExactly("SOLD_OUT", "STORE_BUSY", "CLOSING_SOON", "OUT_OF_DELIVERY_AREA", "ETC");
        assertThat(codes.get(0).get("name").asText()).isEqualTo("재료 소진");
        assertThat(codes.get(0).get("enabled").asBoolean()).isTrue();
    }

    @Test
    void 그룹을_만들고_수정하면_목록에_코드_수와_함께_보인다() {
        JsonNode created = call("code_admin", HttpMethod.POST, GROUPS,
                Map.of("groupCode", "BO_NEW", "name", " 새 그룹 ", "description", "  "), 201);
        assertThat(created.get("name").asText()).isEqualTo("새 그룹");
        assertThat(created.get("description").isNull()).isTrue();

        JsonNode updated = call("code_admin", HttpMethod.PUT, GROUPS + "/BO_NEW",
                Map.of("name", "바꾼 이름", "description", "설명", "version", 0), 200);
        assertThat(updated.get("version").asInt()).isEqualTo(1);

        call("code_admin", HttpMethod.POST, GROUPS + "/BO_NEW/codes", code("A", "가", 1), 201);
        for (JsonNode group : call("code_admin", HttpMethod.GET, GROUPS, null, 200)) {
            if (group.get("groupCode").asText().equals("BO_NEW")) {
                assertThat(group.get("name").asText()).isEqualTo("바꾼 이름");
                assertThat(group.get("description").asText()).isEqualTo("설명");
                assertThat(group.get("codeCount").asInt()).isEqualTo(1);
                return;
            }
        }
        throw new AssertionError("목록에 새 그룹이 없음");
    }

    @Test
    void 코드를_사용_안_함으로_바꿔도_관리_목록에는_남고_바꾼_관리자가_기록된다() {
        call("code_admin", HttpMethod.POST, CODES, code("B", "나", 2), 201);
        call("code_admin", HttpMethod.POST, CODES, code("A", "가", 2), 201);

        call("code_admin", HttpMethod.PUT, CODES + "/B", change("나2", 1, false, 0), 200);

        JsonNode codes = call("code_admin", HttpMethod.GET, CODES, null, 200);
        assertThat(codes.findValuesAsText("code")).containsExactly("B", "A");
        assertThat(codes.get(0).get("name").asText()).isEqualTo("나2");
        assertThat(codes.get(0).get("enabled").asBoolean()).isFalse();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT updated_by FROM common_codes WHERE group_code = 'BO_TEST' AND code = 'B'", String.class))
                .isEqualTo("code_admin");
    }

    @Test
    void 오래된_version으로_수정하면_409이고_앞의_수정이_남는다() {
        call("code_admin", HttpMethod.POST, CODES, code("A", "가", 1), 201);
        call("code_admin", HttpMethod.PUT, CODES + "/A", change("먼저", 1, false, 0), 200);

        JsonNode error = call("code_admin", HttpMethod.PUT, CODES + "/A", change("나중", 1, true, 0), 409);

        assertThat(error.get("message").asText()).contains("다른 관리자가 먼저 수정");
        JsonNode code = call("code_admin", HttpMethod.GET, CODES, null, 200).get(0);
        assertThat(code.get("name").asText()).isEqualTo("먼저");
        assertThat(code.get("enabled").asBoolean()).isFalse();
    }

    @Test
    void 같은_코드를_동시에_만들면_하나만_성공하고_나머지는_409() throws Exception {
        List<Callable<Integer>> requests = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            requests.add(() -> exchange("code_admin", HttpMethod.POST, CODES, code("SAME", "같음", 1))
                    .getStatusCode().value());
        }
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Integer> statuses = new ArrayList<>();
            for (var future : pool.invokeAll(requests)) {
                statuses.add(future.get());
            }
            assertThat(statuses).containsExactlyInAnyOrder(201, 409, 409, 409);
        } finally {
            pool.shutdown();
        }
    }

    @Test
    void 이미_있는_그룹은_409_없는_그룹과_코드는_404() {
        assertThat(call("code_admin", HttpMethod.POST, GROUPS, Map.of("groupCode", "BO_TEST", "name", "중복"), 409)
                .get("message").asText()).isEqualTo("이미 있는 코드 그룹입니다: BO_TEST");
        call("code_admin", HttpMethod.GET, GROUPS + "/BO_NONE/codes", null, 404);
        call("code_admin", HttpMethod.POST, GROUPS + "/BO_NONE/codes", code("A", "가", 1), 404);
        call("code_admin", HttpMethod.PUT, GROUPS + "/BO_NONE", Map.of("name", "가", "version", 0), 404);
        call("code_admin", HttpMethod.PUT, CODES + "/NONE", change("가", 1, true, 0), 404);
    }

    @Test
    void 잘못된_입력은_400이고_이유를_알려준다() {
        JsonNode error = call("code_admin", HttpMethod.POST, CODES, code("lower-case", "가", 1), 400);
        assertThat(error.get("message").asText()).startsWith("코드는 영문 대문자로");
        assertThat(error.get("path").asText()).isEqualTo(CODES);

        call("code_admin", HttpMethod.POST, CODES, code("A".repeat(51), "가", 1), 400);
        call("code_admin", HttpMethod.POST, CODES, code("A", " ", 1), 400);
        call("code_admin", HttpMethod.POST, CODES, code("A", "가", -1), 400);
        call("code_admin", HttpMethod.POST, CODES, Map.of("code", "A", "name", "가", "sortOrder", "글자"), 400);
        call("code_admin", HttpMethod.PUT, CODES + "/A", Map.of("name", "가", "sortOrder", 1, "enabled", true), 400);
    }

    @Test
    void 체험_관리자는_조회만_할_수_있다() {
        call("demoadmin", HttpMethod.GET, GROUPS, null, 200);
        call("demoadmin", HttpMethod.GET, CODES, null, 200);

        JsonNode error = call("demoadmin", HttpMethod.POST, CODES, code("A", "가", 1), 403);
        assertThat(error.get("code").asText()).isEqualTo("DEMO_ADMIN_SCOPE");
        call("demoadmin", HttpMethod.PUT, GROUPS + "/BO_TEST", Map.of("name", "가", "version", 0), 403);
        assertThat(call("code_admin", HttpMethod.GET, CODES, null, 200)).isEmpty();
    }

    @Test
    void 관리자가_아니면_조회도_403이고_code는_없다() {
        assertThat(call("code_owner", HttpMethod.GET, GROUPS, null, 403).get("code").isNull()).isTrue();
    }

    private Map<String, Object> code(String code, String name, int sortOrder) {
        return Map.of("code", code, "name", name, "sortOrder", sortOrder);
    }

    private Map<String, Object> change(String name, int sortOrder, boolean enabled, int version) {
        return new HashMap<>(Map.of("name", name, "sortOrder", sortOrder, "enabled", enabled, "version", version));
    }
}
