package com.sparta.deliverybackoffice.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class JwtAuthenticationFilterTest {

    @Test
    void 역할을_조회할_수_없으면_503으로_막고_요청을_넘기지_않는다() throws Exception {
        AccessTokenVerifier verifier = mock(AccessTokenVerifier.class);
        UserRoleMapper mapper = mock(UserRoleMapper.class);
        when(verifier.verifyAndGetUsername("token")).thenReturn("bo_admin");
        when(mapper.findRoleByUsername("bo_admin")).thenThrow(new DataAccessResourceFailureException("DB 중단"));

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/backoffice/any");
        request.addHeader("Authorization", "Bearer token");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        new JwtAuthenticationFilter(verifier, mapper, new ErrorResponseWriter(new ObjectMapper()), "demoadmin")
                .doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(503);
        assertThat(chain.getRequest()).isNull();
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }
}
