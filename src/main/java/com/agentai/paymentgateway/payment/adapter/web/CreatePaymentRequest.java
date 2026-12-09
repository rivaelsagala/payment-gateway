package com.agentai.paymentgateway.payment.adapter.web;

import com.agentai.paymentgateway.payment.domain.PaymentMethod;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record CreatePaymentRequest(
        @Min(value = 1, message = "amountMinor must be at least 1")
        long amountMinor,

        @NotBlank(message = "currency is required")
        @Pattern(regexp = "[A-Z]{3}", message = "currency must be a 3-letter ISO code")
        String currency,

        @NotNull(message = "method is required")
        PaymentMethod method) {
}
