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
                // 쿠키로 인증하지 않아 CSRF 대상이 아니다
                .csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        // 오류가 나면 컨테이너가 /error로 다시 보낸다. 여기서 막으면 500이 401로 보인다
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.GET, "/actuator/health").permitAll()
                        // 새 API의 규칙을 빠뜨려도 열리지 않도록 나머지는 모두 ADMIN으로 막는다.
                        // 조회가 아니면 체험 관리자도 막는다. 조회 범위는 DemoScope로 따로 좁혀야 한다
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
                            // 관리자인데 거절됐다면 쓰기 권한이 없는 체험 관리자다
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
