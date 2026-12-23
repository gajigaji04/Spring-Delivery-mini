package com.sparta.deliverybackoffice.auth;

import jakarta.servlet.DispatcherType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, AccessTokenVerifier verifier,
                                                   UserRoleMapper userRoleMapper,
                                                   ErrorResponseWriter errorWriter,
                                                   @Value("${demo-data.admin-username}") String demoAdminUsername) throws Exception {
        return http
                // 인증을 쿠키가 아니라 Authorization 헤더로만 하므로 CSRF 대상이 아님 (기존 앱과 같음)
                .csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        // 처리 중 오류가 나면 컨테이너가 /error로 다시 보내는데, 막으면 500이 401로 바뀌어 보임
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.GET, "/actuator/health").permitAll()
                        // 관리자 전용 모듈이라 나머지는 전부 ADMIN — 새 API의 규칙을 빠뜨려도 열리지 않음
                        // 조회(GET)가 아니면 체험 관리자도 막음: 누구나 비밀번호 없이 들어오는 계정이라 운영 설정을 바꾸면 안 됨
                        // (회원·주문을 조회하는 API는 여기에 더해 데모 데이터로 범위를 좁혀야 함)
                        .requestMatchers(HttpMethod.GET).hasAuthority(JwtAuthenticationFilter.ADMIN_ROLE)
                        .anyRequest().hasAuthority(JwtAuthenticationFilter.WRITE_AUTHORITY))
                .exceptionHandling(exception -> exception
                        .authenticationEntryPoint((request, response, e) -> {
                            String code = (String) request.getAttribute(JwtAuthenticationFilter.AUTH_ERROR_ATTRIBUTE);
                            String message = JwtAuthenticationFilter.TOKEN_EXPIRED.equals(code) ? "토큰이 만료되었습니다."
                                    : JwtAuthenticationFilter.TOKEN_INVALID.equals(code) ? "유효하지 않은 토큰입니다."
                                    : "인증이 필요합니다.";
                            errorWriter.write(request, response, HttpStatus.UNAUTHORIZED, code, message);
                        })
                        .accessDeniedHandler((request, response, e) -> {
                            // 관리자인데 거절됐다면 쓰기 권한이 없는 체험 관리자 — 기존 앱과 같은 code로 이유를 알림
                            if (isAdmin(SecurityContextHolder.getContext().getAuthentication())) {
                                errorWriter.write(request, response, HttpStatus.FORBIDDEN, "DEMO_ADMIN_SCOPE",
                                        "체험 관리자는 조회만 할 수 있습니다.");
                                return;
                            }
                            errorWriter.write(request, response, HttpStatus.FORBIDDEN, null, "권한이 없습니다.");
                        }))
                .addFilterBefore(new JwtAuthenticationFilter(verifier, userRoleMapper, errorWriter, demoAdminUsername),
                        UsernamePasswordAuthenticationFilter.class)
                .build();
    }

    private static boolean isAdmin(Authentication authentication) {
        return authentication != null && authentication.getAuthorities().stream()
                .anyMatch(authority -> JwtAuthenticationFilter.ADMIN_ROLE.equals(authority.getAuthority()));
    }
}
