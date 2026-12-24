package com.sparta.springdeliverymini.mail;

import com.sparta.springdeliverymini.config.MailProperties;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;

// Brevo의 HTTPS API로 보낸다. Render 무료 배포는 SMTP 포트를 막는다.
// 예외 메시지와 로그에 API 키와 받는 주소를 넣지 않는다
@Slf4j
public class BrevoEmailSender implements EmailSender {

    private static final int MAX_ERROR_BODY_LENGTH = 200;

    private final HttpClient httpClient;
    private final URI apiUri;
    private final String apiKey;
    private final String fromAddress;
    private final String fromName;
    private final Duration readTimeout;
    private final ObjectMapper objectMapper;

    BrevoEmailSender(HttpClient httpClient, URI apiUri, String apiKey, String fromAddress, String fromName,
                     Duration readTimeout, ObjectMapper objectMapper) {
        this.httpClient = httpClient;
        this.apiUri = apiUri;
        this.apiKey = apiKey;
        this.fromAddress = fromAddress;
        this.fromName = fromName;
        this.readTimeout = readTimeout;
        this.objectMapper = objectMapper;
    }

    public static BrevoEmailSender create(MailProperties properties, ObjectMapper objectMapper) {
        MailProperties.Brevo brevo = properties.brevo();
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(brevo.connectTimeout())
                // API 키 헤더가 다른 곳으로 가지 않게 한다
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        log.info("메일 발송기: Brevo API (connectTimeout={}, readTimeout={})", brevo.connectTimeout(), brevo.readTimeout());
        return new BrevoEmailSender(httpClient, URI.create(brevo.apiUrl().trim()), brevo.apiKey().trim(),
                properties.fromAddress().trim(), properties.fromName(), brevo.readTimeout(), objectMapper);
    }

    @Override
    public void send(EmailMessage message) {
        HttpRequest request = HttpRequest.newBuilder(apiUri)
                .timeout(readTimeout)
                .header("Content-Type", "application/json; charset=utf-8")
                .header("Accept", "application/json")
                .header("api-key", apiKey)
                .POST(HttpRequest.BodyPublishers.ofString(body(message), StandardCharsets.UTF_8))
                .build();

        HttpResponse<String> response;
        try {
            response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (HttpConnectTimeoutException e) {
            throw new EmailSendException("Brevo 연결 시간 초과");
        } catch (HttpTimeoutException e) {
            throw new EmailSendException("Brevo 응답 시간 초과");
        } catch (IOException e) {
            throw new EmailSendException("Brevo 요청 실패 (" + e.getClass().getSimpleName() + ")");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new EmailSendException("Brevo 요청 중 인터럽트");
        }

        int status = response.statusCode();
        if (status < 200 || status >= 300) {
            // 원인을 알 수 있게 앞부분만 남긴다
            String body = response.body() == null ? "" : response.body();
            throw new EmailSendException("Brevo 응답 " + status + ": "
                    + body.substring(0, Math.min(body.length(), MAX_ERROR_BODY_LENGTH)));
        }
    }

    String body(EmailMessage message) {
        return objectMapper.writeValueAsString(Map.of(
                "sender", Map.of("email", fromAddress, "name", fromName),
                "to", List.of(Map.of("email", message.to())),
                "subject", message.subject(),
                "textContent", message.text()));
    }
}
