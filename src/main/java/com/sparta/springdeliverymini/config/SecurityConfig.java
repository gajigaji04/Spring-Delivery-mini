package com.sparta.springdeliverymini.config;

import lombok.RequiredArgsConstructor;
import com.sparta.springdeliverymini.exception.ApiErrorResponse;
import com.sparta.springdeliverymini.exception.ErrorCode;
import com.sparta.springdeliverymini.jwt.JwtAuthenticationFilter;
import com.sparta.springdeliverymini.jwt.JwtProvider;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import jakarta.servlet.DispatcherType;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

@Slf4j
@Configuration
@RequiredArgsConstructor
// SecurityConfig만 가져오는 @WebMvcTest에서도 CORS 설정이 적용되도록 등록한다
@EnableConfigurationProperties(CorsProperties.class)
public class SecurityConfig {

    private final JwtProvider jwtProvider;
    private final ObjectMapper objectMapper;
    private final CorsProperties corsProperties;
    private final ObjectProvider<SocialLoginConfig.SocialLoginSecurity> socialLoginSecurity;

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                // 허용한 출처의 Preflight는 CorsFilter가 인증 전에 응답하므로 OPTIONS를 따로 열지 않는다
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                .csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        // SSE 연결이 끝날 때 컨테이너가 보내는 내부 디스패치. 원래 요청에서 이미 권한을 확인했다
                        .dispatcherTypeMatchers(DispatcherType.ASYNC).permitAll()
                        .requestMatchers("/api/users/signup", "/api/users/login", "/error").permitAll()

                        // Access Token이 만료된 뒤에 부르는 API라 쿠키의 Refresh Token을 AuthTokenService가 검증한다
                        .requestMatchers(HttpMethod.POST, "/api/users/refresh", "/api/users/logout").permitAll()
                        // 로그인할 수 없는 사람이 쓴다. 남용은 PasswordResetService의 재요청 간격으로 막는다
                        .requestMatchers(HttpMethod.POST, "/api/users/password-reset", "/api/users/password-reset/confirm").permitAll()
                        // 메일 링크는 로그인하지 않은 브라우저에서도 열린다. 1회용 토큰이 권한이다
                        .requestMatchers(HttpMethod.POST, "/api/users/email-verification/confirm").permitAll()

                        // 소셜 로그인 시작과 콜백은 Spring Security 필터가 처리한다. 꺼진 공급자는 필터를 지나 404가 된다
                        .requestMatchers("/oauth2/authorization/**", "/login/oauth2/code/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/users/social/providers").permitAll()
                        // 데모가 꺼져 있으면 빈 목록과 404만 응답한다
                        .requestMatchers(HttpMethod.GET, "/api/users/demo-accounts").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/users/demo-login/admin").permitAll()

                        // 모니터링 도구는 JWT를 받을 수 없다. 어떤 엔드포인트를 노출할지는 프로필 설정이 정한다
                        .requestMatchers("/actuator/health", "/actuator/health/**", "/actuator/prometheus").permitAll()
                        // 설정과 환경 정보가 들어 있어 노출하더라도 ADMIN만
                        .requestMatchers("/actuator/**").hasRole("ADMIN")

                        // local, dev 프로필에서만 켜진다
                        .requestMatchers("/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs", "/v3/api-docs/**").permitAll()

                        // 아래 역할 규칙은 1차 확인이고, 본인 매장이나 본인 주문인지는 Service에서 DB 기준으로 확인한다
                        .requestMatchers(HttpMethod.GET, "/api/stores/*/orders").hasRole("OWNER")

                        .requestMatchers(HttpMethod.GET, "/api/stores/*/settlements").hasRole("OWNER")

                        .requestMatchers(HttpMethod.GET,
                                "/api/stores/*/daily-settlements", "/api/stores/*/daily-settlements/*").hasRole("OWNER")

                        .requestMatchers(HttpMethod.GET, "/api/settlements").hasRole("OWNER")

                        .requestMatchers(HttpMethod.GET, "/api/stores", "/api/stores/*").permitAll()

                        .requestMatchers(HttpMethod.POST, "/api/stores").hasRole("OWNER")

                        .requestMatchers(HttpMethod.PUT, "/api/stores/*").hasRole("OWNER")

                        .requestMatchers(HttpMethod.GET, "/api/menus/**").permitAll()

                        .requestMatchers(HttpMethod.POST, "/api/menus/**").hasRole("OWNER")

                        .requestMatchers(HttpMethod.POST, "/api/orders/**").hasRole("CUSTOMER")

                        .requestMatchers(HttpMethod.PATCH, "/api/orders/*/cancel").hasRole("CUSTOMER")

                        .requestMatchers(HttpMethod.PATCH, "/api/orders/*/status").hasRole("OWNER")

                        .requestMatchers(HttpMethod.PATCH, "/api/orders/*/reject").hasRole("OWNER")
                        .requestMatchers(HttpMethod.GET, "/api/order-reject-reasons").hasRole("OWNER")

                        .requestMatchers(HttpMethod.POST, "/api/payments/**").hasRole("CUSTOMER")

                        .requestMatchers(HttpMethod.GET, "/api/orders/*").hasAnyRole("CUSTOMER", "OWNER")

                        .requestMatchers(HttpMethod.GET, "/api/payments", "/api/payments/*").hasRole("CUSTOMER")
                        .requestMatchers(HttpMethod.GET, "/api/payments/toss/config").hasRole("CUSTOMER")

                        .requestMatchers(HttpMethod.POST, "/api/owner-applications").hasRole("CUSTOMER")

                        // 사장님 실시간 주문 알림(SSE)
                        .requestMatchers(HttpMethod.GET, "/api/owner/order-events").hasRole("OWNER")

                        .requestMatchers("/api/admin/**").hasRole("ADMIN")

                        .anyRequest().authenticated()
                )
                .exceptionHandling(exception -> exception
                        // 토큰이 만료됐으면 재발급, 위조됐으면 재로그인하도록 code로 구분한다
                        .authenticationEntryPoint((request, response, authException) -> {
                            Object code = request.getAttribute(JwtAuthenticationFilter.AUTH_ERROR_ATTRIBUTE);
                            if (code == ErrorCode.TOKEN_EXPIRED) {
                                writeError(request, response, HttpStatus.UNAUTHORIZED, ErrorCode.TOKEN_EXPIRED,
                                        "토큰이 만료되었습니다.");
                            } else if (code == ErrorCode.TOKEN_INVALID) {
                                writeError(request, response, HttpStatus.UNAUTHORIZED, ErrorCode.TOKEN_INVALID,
                                        "유효하지 않은 토큰입니다.");
                            } else {
                                writeError(request, response, HttpStatus.UNAUTHORIZED, "인증이 필요합니다.");
                            }
                        })
                        .accessDeniedHandler((request, response, accessDeniedException) ->
                                writeError(request, response, HttpStatus.FORBIDDEN, "권한이 없습니다."))
                )
                .addFilterBefore(new JwtAuthenticationFilter(jwtProvider), UsernamePasswordAuthenticationFilter.class);
        // SecurityConfig만 가져오는 @WebMvcTest에는 SocialLoginConfig가 없다.
        // 로그인 시작 기록은 세션 대신 쿠키에 두므로 STATELESS를 유지한다
        SocialLoginConfig.SocialLoginSecurity social = socialLoginSecurity.getIfAvailable();
        if (social != null) {
            social.configure(http);
        }
        return http.build();
    }

    // Refresh Token을 쿠키로 주고받아야 해서 allowCredentials를 켠다. 그래서 허용 출처에 와일드카드를 쓰면 안 된다
    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(corsProperties.allowedOrigins());
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        // 목록에 없는 헤더를 보내면 Preflight가 거부된다
        config.setAllowedHeaders(List.of("Authorization", "Content-Type", "Idempotency-Key", "X-Trace-Id"));
        // 브라우저 JS는 여기 적은 응답 헤더만 읽을 수 있다
        config.setExposedHeaders(List.of(
                "X-Has-Next", "X-Next-After-Id", "X-Page", "X-Size", "X-Trace-Id", "Idempotent-Replayed"));
        config.setAllowCredentials(true);
        config.setMaxAge(Duration.ofHours(1));

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }

    // Security 필터의 401, 403은 GlobalExceptionHandler를 거치지 않아 같은 형식으로 직접 쓴다
    private void writeError(HttpServletRequest request, HttpServletResponse response,
                            HttpStatus status, String message) throws IOException {
        writeError(request, response, status, null, message);
    }

    private void writeError(HttpServletRequest request, HttpServletResponse response,
                            HttpStatus status, ErrorCode code, String message) throws IOException {
        log.warn("요청 실패 status={} code={} message={}", status.value(), code, message);
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(objectMapper.writeValueAsString(
                ApiErrorResponse.of(status, code, message, request.getRequestURI())));
    }
}
