package com.sparta.springdeliverymini.config;

import com.sparta.springdeliverymini.entity.PaymentFee;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;

// 공통 플랫폼 수수료율. 매장 수수료율이 없는 매장에 쓴다. 0.05면 5%
@ConfigurationProperties(prefix = "payment.fee")
public record PaymentFeeProperties(BigDecimal rate) {

    public PaymentFeeProperties {
        PaymentFee.validateRate(rate);
    }
}
