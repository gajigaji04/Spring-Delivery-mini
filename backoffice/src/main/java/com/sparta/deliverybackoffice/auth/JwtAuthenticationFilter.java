package com.sparta.deliverybackoffice.auth;

import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

// 토큰의 역할은 최대 15분 전 값이라 권한을 회수해도 통과한다. 그래서 요청마다 DB에서 역할을 확인한다.
// 컴포넌트로 등록하면 보안 체인 밖에서 한 번 더 실행되므로 SecurityConfig에서 만든다
class JwtAuthenticationFilter extends OncePerRequestFilter {

    static final String AUTH_ERROR_ATTRIBUTE = JwtAuthenticationFilter.class.getName() + ".AUTH_ERROR";
    static final String TOKEN_EXPIRED = "TOKEN_EXPIRED";
    static final String TOKEN_INVALID = "TOKEN_INVALID";

    static final String ADMIN_ROLE = "ROLE_ADMIN";
    // 체험 관리자에게는 주지 않는다
    static final String WRITE_AUTHORITY = "BACKOFFICE_WRITE";

    private static final Logger log = LoggerFactory.getLogger(JwtAuthenticationFilter.class);
    private static final String BEARER_PREFIX = "Bearer ";

    private final AccessTokenVerifier verifier;
    private final UserRoleMapper userRoleMapper;
    private final ErrorResponseWriter errorWriter;
    private final String demoAdminUsername;

    JwtAuthenticationFilter(AccessTokenVerifier verifier, UserRoleMapper userRoleMapper, ErrorResponseWriter errorWriter,
                            String demoAdminUsername) {
        this.verifier = verifier;
        this.userRoleMapper = userRoleMapper;
        this.errorWriter = errorWriter;
        this.demoAdminUsername = demoAdminUsername;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header != null && header.startsWith(BEARER_PREFIX)) {
            try {
                authenticate(request, header.substring(BEARER_PREFIX.length()));
            } catch (DataAccessException e) {
                // 역할을 확인할 수 없으면 통과시키지 않음. 재로그인으로 풀리는 문제가 아니라 401 대신 503
                log.error("역할 조회 실패", e);
                errorWriter.write(request, response, HttpStatus.SERVICE_UNAVAILABLE, null,
                        "일시적으로 요청을 처리할 수 없습니다. 잠시 후 다시 시도해주세요.");
                return;
            }
        }
        filterChain.doFilter(request, response);
    }

    private void authenticate(HttpServletRequest request, String token) {
        String username;
        try {
            username = verifier.verifyAndGetUsername(token);
        } catch (ExpiredJwtException e) {
            // 프론트가 재발급한다
            request.setAttribute(AUTH_ERROR_ATTRIBUTE, TOKEN_EXPIRED);
            return;
        } catch (JwtException | IllegalArgumentException e) {
            // 다시 로그인해야 한다
            request.setAttribute(AUTH_ERROR_ATTRIBUTE, TOKEN_INVALID);
            return;
        }

        String role = username == null ? null : userRoleMapper.findRoleByUsername(username);
        if (role == null) {
            // 토큰 발급 뒤 회원이 삭제된 경우
            request.setAttribute(AUTH_ERROR_ATTRIBUTE, TOKEN_INVALID);
            return;
        }
        List<GrantedAuthority> authorities = new ArrayList<>();
        authorities.add(new SimpleGrantedAuthority("ROLE_" + role));
        if (ADMIN_ROLE.equals("ROLE_" + role) && !username.equals(demoAdminUsername)) {
            authorities.add(new SimpleGrantedAuthority(WRITE_AUTHORITY));
        }
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(username, null, authorities));
    }
}
