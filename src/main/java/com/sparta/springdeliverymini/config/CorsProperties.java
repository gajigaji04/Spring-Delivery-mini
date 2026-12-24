package com.sparta.springdeliverymini.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;
import java.util.regex.Pattern;

// cors.*
//
// 비어 있으면 다른 출처의 브라우저 요청을 모두 막는다.
@ConfigurationProperties(prefix = "cors")
public record CorsProperties(List<String> allowedOrigins) {

    // Origin 헤더에는 끝 슬래시가 없다. "http://localhost:5173/"로 적으면 조용히 모두 막히므로 기동할 때 거부한다
    private static final Pattern ORIGIN = Pattern.compile("^https?://[^/\\s*?#]+$");

    public CorsProperties {
        allowedOrigins = allowedOrigins == null ? List.of() : allowedOrigins.stream()
                .map(String::trim)
                .filter(origin -> !origin.isEmpty())
                .toList();
        for (String origin : allowedOrigins) {
            // 모든 출처를 허용하면 어느 사이트에서든 API를 호출할 수 있다
            if (origin.contains("*")) {
                throw new IllegalArgumentException("cors.allowed-origins에 와일드카드(*)는 사용할 수 없습니다: " + origin);
            }
            if (!ORIGIN.matcher(origin).matches()) {
                throw new IllegalArgumentException(
                        "cors.allowed-origins는 scheme://host[:port] 형식이어야 합니다 (경로·끝 슬래시 없이): " + origin);
            }
        }
    }
}
