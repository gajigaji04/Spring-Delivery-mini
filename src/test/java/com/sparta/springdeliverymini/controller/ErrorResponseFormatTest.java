package com.sparta.springdeliverymini.controller;

import com.sparta.springdeliverymini.config.SecurityConfig;
import com.sparta.springdeliverymini.entity.Role;
import com.sparta.springdeliverymini.exception.InvalidPaymentStatusException;
import com.sparta.springdeliverymini.jwt.JwtProvider;
import com.sparta.springdeliverymini.logging.TraceIdFilter;
import com.sparta.springdeliverymini.service.AdminPaymentService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Security 필터, GlobalExceptionHandler, Spring 표준 예외가 모두 같은 형식으로 응답하고
// 본문의 traceId가 응답 헤더와 서버 로그의 값과 같은지 확인한다
@WebMvcTest(AdminPaymentController.class)
@Import({SecurityConfig.class, JwtProvider.class, TraceIdFilter.class})
class ErrorResponseFormatTest {

    private static final String REFUND_URL = "/api/admin/payments/1/refund";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtProvider jwtProvider;

    @MockitoBean
    private AdminPaymentService adminPaymentService;

    private String adminBearer() {
        return "Bearer " + jwtProvider.createToken("admin", Role.ADMIN);
    }

    private static String traceIdHeader(MvcResult result) {
        return result.getResponse().getHeader(TraceIdFilter.TRACE_ID_HEADER);
    }

    @Test
    void 인증_실패_401도_공통_형식이고_traceId가_헤더와_같다() throws Exception {
        MvcResult result = mockMvc.perform(patch(REFUND_URL))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.error").value("Unauthorized"))
                .andExpect(jsonPath("$.message").value("인증이 필요합니다.")) // 기존 message 유지
                .andExpect(jsonPath("$.path").value(REFUND_URL))
                .andReturn();

        assertThat(traceIdHeader(result)).isNotBlank();
        assertThat(result.getResponse().getContentAsString()).contains("\"traceId\":\"" + traceIdHeader(result) + "\"");
    }

    @Test
    void 권한_없음_403도_공통_형식이다() throws Exception {
        mockMvc.perform(patch(REFUND_URL)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwtProvider.createToken("owner", Role.OWNER)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.error").value("Forbidden"))
                .andExpect(jsonPath("$.message").value("권한이 없습니다."))
                .andExpect(jsonPath("$.traceId").isNotEmpty());
    }

    @Test
    void 상태_전이_위반_409는_클라이언트가_보낸_traceId를_그대로_돌려준다() throws Exception {
        given(adminPaymentService.refund(anyLong(), anyString()))
                .willThrow(new InvalidPaymentStatusException("완료된 결제만 환불할 수 있습니다. 현재 상태: REFUNDED"));

        mockMvc.perform(patch(REFUND_URL)
                        .header(HttpHeaders.AUTHORIZATION, adminBearer())
                        .header(TraceIdFilter.TRACE_ID_HEADER, "client-trace-0001"))
                .andExpect(status().isConflict())
                .andExpect(header().string(TraceIdFilter.TRACE_ID_HEADER, "client-trace-0001"))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.error").value("Conflict"))
                .andExpect(jsonPath("$.message").value("완료된 결제만 환불할 수 있습니다. 현재 상태: REFUNDED"))
                .andExpect(jsonPath("$.path").value(REFUND_URL))
                .andExpect(jsonPath("$.traceId").value("client-trace-0001"));
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void 예상하지_못한_예외는_500_공통_메시지로_응답하고_같은_traceId로_스택_트레이스를_남긴다(CapturedOutput output)
            throws Exception {
        given(adminPaymentService.refund(anyLong(), anyString()))
                .willThrow(new IllegalStateException("내부 구현 상세 메시지"));

        MvcResult result = mockMvc.perform(patch(REFUND_URL).header(HttpHeaders.AUTHORIZATION, adminBearer()))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.status").value(500))
                .andExpect(jsonPath("$.message").value(containsString("traceId")))
                .andReturn();

        String traceId = traceIdHeader(result);
        // 내부 예외 메시지는 응답에 나오지 않는다
        assertThat(result.getResponse().getContentAsString()).doesNotContain("내부 구현 상세 메시지");
        // 응답의 traceId로 로그에서 원인을 찾을 수 있다
        assertThat(output).contains("[" + traceId + "]")
                .contains("처리되지 않은 예외 PATCH " + REFUND_URL)
                .contains("java.lang.IllegalStateException: 내부 구현 상세 메시지");
        // 요청 로그에도 같은 traceId가 남는다
        assertThat(output).contains("HTTP PATCH " + REFUND_URL + " status=500");
    }

    // DB가 잠시 응답하지 못한 것이라 500이 아니라 다시 시도할 수 있는 503이다
    @Test
    void DB_잠금_대기_초과와_커넥션_부족은_503_공통_형식으로_응답한다() throws Exception {
        RuntimeException[] failures = {
                new CannotAcquireLockException("could not obtain lock on row in relation \"stores\""),
                new QueryTimeoutException("canceling statement due to statement timeout"),
                new CannotCreateTransactionException("Could not open JPA EntityManager for transaction")
        };
        for (RuntimeException failure : failures) {
            // 앞 반복에서 이미 예외를 던지도록 지정돼 있으므로 호출 없이 다시 지정 (willThrow().given() 형식)
            willThrow(failure).given(adminPaymentService).refund(anyLong(), anyString());

            MvcResult result = mockMvc.perform(patch(REFUND_URL).header(HttpHeaders.AUTHORIZATION, adminBearer()))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.status").value(503))
                    .andExpect(jsonPath("$.message").value("일시적으로 요청을 처리할 수 없습니다. 잠시 후 다시 시도해 주세요."))
                    .andExpect(jsonPath("$.traceId").isNotEmpty())
                    .andReturn();
            // 테이블 이름 같은 DB 오류 내용은 응답에 나오지 않는다
            assertThat(result.getResponse().getContentAsString()).doesNotContain("stores").doesNotContain("statement");
        }
    }

    @Test
    void 지원하지_않는_메서드_405도_공통_형식이고_Allow_헤더를_유지한다() throws Exception {
        mockMvc.perform(get(REFUND_URL).header(HttpHeaders.AUTHORIZATION, adminBearer()))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(header().string(HttpHeaders.ALLOW, containsString("PATCH")))
                .andExpect(jsonPath("$.status").value(405))
                .andExpect(jsonPath("$.message").value("지원하지 않는 HTTP 메서드입니다."))
                .andExpect(jsonPath("$.traceId").isNotEmpty());
    }

    @Test
    void 없는_경로_404도_공통_형식이다() throws Exception {
        mockMvc.perform(get("/api/admin/unknown").header(HttpHeaders.AUTHORIZATION, adminBearer()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message").value("요청한 경로를 찾을 수 없습니다."))
                .andExpect(jsonPath("$.path").value("/api/admin/unknown"));
    }
}
