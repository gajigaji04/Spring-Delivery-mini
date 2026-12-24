package com.sparta.springdeliverymini.controller;

import com.sparta.springdeliverymini.config.SecurityConfig;
import com.sparta.springdeliverymini.dto.PageQuery;
import com.sparta.springdeliverymini.entity.ReconciliationKind;
import com.sparta.springdeliverymini.entity.ReconciliationMismatchStatus;
import com.sparta.springdeliverymini.entity.Role;
import com.sparta.springdeliverymini.jwt.JwtProvider;
import com.sparta.springdeliverymini.service.AdminPaymentAttemptService;
import com.sparta.springdeliverymini.service.AdminReconciliationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.SliceImpl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDate;
import java.util.List;

import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 관리자 토스 대사 API의 URL 단위 권한 규칙·요청 변환 (V33)
@WebMvcTest({AdminReconciliationController.class, AdminPaymentAttemptController.class})
@Import({SecurityConfig.class, JwtProvider.class})
class AdminReconciliationSecurityTest {

    private static final String BASE = "/api/admin/reconciliations";

    @Autowired private MockMvc mockMvc;
    @Autowired private JwtProvider jwtProvider;
    @MockitoBean private AdminReconciliationService adminReconciliationService;
    @MockitoBean private AdminPaymentAttemptService adminPaymentAttemptService;

    @Test
    void 토큰이_없으면_401이고_OWNER와_CUSTOMER는_403이다() throws Exception {
        mockMvc.perform(get(BASE)).andExpect(status().isUnauthorized());
        for (Role role : new Role[]{Role.OWNER, Role.CUSTOMER}) {
            String token = "Bearer " + jwtProvider.createToken("user1", role);
            mockMvc.perform(get(BASE).header(HttpHeaders.AUTHORIZATION, token)).andExpect(status().isForbidden());
            mockMvc.perform(get(BASE + "/mismatches").header(HttpHeaders.AUTHORIZATION, token))
                    .andExpect(status().isForbidden());
            mockMvc.perform(post(BASE).param("date", "2026-12-23").header(HttpHeaders.AUTHORIZATION, token))
                    .andExpect(status().isForbidden());
        }
        verifyNoInteractions(adminReconciliationService);
    }

    @Test
    void 처리_API는_ADMIN만_쓰고_처리_내용이_비면_400이다() throws Exception {
        for (String path : new String[]{BASE + "/mismatches/1/close", "/api/admin/payment-attempts/1/close"}) {
            mockMvc.perform(close(path, Role.OWNER, "확인함")).andExpect(status().isForbidden());
            mockMvc.perform(close(path, Role.ADMIN, " ")).andExpect(status().isBadRequest());
        }
        verifyNoInteractions(adminReconciliationService, adminPaymentAttemptService);

        mockMvc.perform(close(BASE + "/mismatches/1/close", Role.ADMIN, "확인함")).andExpect(status().isNoContent());
        verify(adminReconciliationService).closeMismatch(1L, "확인함", "user1");
        mockMvc.perform(close("/api/admin/payment-attempts/1/close", Role.ADMIN, "확인함")).andExpect(status().isOk());
        verify(adminPaymentAttemptService).close(1L, "확인함", "user1");
    }

    private MockHttpServletRequestBuilder close(String path, Role role, String note) {
        return patch(path).header(HttpHeaders.AUTHORIZATION, "Bearer " + jwtProvider.createToken("user1", role))
                .contentType(MediaType.APPLICATION_JSON).content("{\"note\": \"" + note + "\"}");
    }

    @Test
    void ADMIN은_날짜로_실행하고_기본으로_열린_불일치를_조회한다() throws Exception {
        String token = "Bearer " + jwtProvider.createToken("admin", Role.ADMIN);
        given(adminReconciliationService.getMismatches(ReconciliationMismatchStatus.OPEN, PageQuery.of(0, 20), "admin"))
                .willReturn(new SliceImpl<>(List.of()));

        mockMvc.perform(get(BASE + "/mismatches").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isOk()).andExpect(header().string("X-Has-Next", "false"));
        mockMvc.perform(post(BASE).param("date", "2026-12-23").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isCreated());
        verify(adminReconciliationService).run(ReconciliationKind.TOSS, LocalDate.of(2026, 12, 23), "admin");
        mockMvc.perform(post(BASE).param("date", "어제").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isBadRequest());
    }
}
