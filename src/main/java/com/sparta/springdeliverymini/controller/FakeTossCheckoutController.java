package com.sparta.springdeliverymini.controller;

import com.sparta.springdeliverymini.exception.ApiException;
import com.sparta.springdeliverymini.pg.FakeTossPaymentsClient;
import com.sparta.springdeliverymini.pg.FakeTossPaymentsClient.Scenario;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

// 토스 결제창 대신 결제 키를 발급한다. fake 모드가 아니면 등록되지 않아 404다.
// 금액은 받은 그대로 기록하고, 승인할 때 실제와 같이 주문 총액과 비교한다
@RestController
@RequestMapping("/api/payments/fake-toss")
@RequiredArgsConstructor
@ConditionalOnProperty(name = "toss.payments.mode", havingValue = "fake")
public class FakeTossCheckoutController {

    private final FakeTossPaymentsClient fakeTossPaymentsClient;

    public record AuthorizeRequest(@NotBlank String tossOrderId, @NotNull @Positive Long amount, Scenario scenario) {
    }

    public record AuthorizeResponse(String paymentKey) {
    }

    @PostMapping("/authorize")
    public AuthorizeResponse authorize(@Valid @RequestBody AuthorizeRequest request) {
        try {
            return new AuthorizeResponse(
                    fakeTossPaymentsClient.authorize(request.tossOrderId(), request.amount(), request.scenario()));
        } catch (IllegalArgumentException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }
}
