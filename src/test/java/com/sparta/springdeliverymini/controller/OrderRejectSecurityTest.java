package com.sparta.springdeliverymini.controller;

import com.sparta.springdeliverymini.config.SecurityConfig;
import com.sparta.springdeliverymini.entity.Role;
import com.sparta.springdeliverymini.jwt.JwtProvider;
import com.sparta.springdeliverymini.service.OrderService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(OrderController.class)
@Import({SecurityConfig.class, JwtProvider.class})
class OrderRejectSecurityTest {

    private static final String BODY = "{\"reasonCode\": \"SOLD_OUT\", \"detail\": \"닭 없음\"}";

    @Autowired private MockMvc mockMvc;
    @Autowired private JwtProvider jwtProvider;
    @MockitoBean private OrderService orderService;

    @Test
    void OWNER는_주문을_거절할_수_있다() throws Exception {
        mockMvc.perform(patch("/api/orders/1/reject").header(HttpHeaders.AUTHORIZATION, bearer(Role.OWNER))
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isNoContent());

        verify(orderService).rejectOrder(1L, "user1", "SOLD_OUT", "닭 없음");
    }

    @ParameterizedTest
    @EnumSource(value = Role.class, names = "OWNER", mode = EnumSource.Mode.EXCLUDE)
    void OWNER가_아니면_거절도_사유_목록_조회도_403(Role role) throws Exception {
        mockMvc.perform(patch("/api/orders/1/reject").header(HttpHeaders.AUTHORIZATION, bearer(role))
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/order-reject-reasons").header(HttpHeaders.AUTHORIZATION, bearer(role)))
                .andExpect(status().isForbidden());

        verifyNoInteractions(orderService);
    }

    @Test
    void 토큰이_없으면_401_사유가_없으면_400() throws Exception {
        mockMvc.perform(patch("/api/orders/1/reject").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(patch("/api/orders/1/reject").header(HttpHeaders.AUTHORIZATION, bearer(Role.OWNER))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reasonCode\": \" \"}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(orderService);
    }

    private String bearer(Role role) {
        return "Bearer " + jwtProvider.createToken("user1", role);
    }
}
