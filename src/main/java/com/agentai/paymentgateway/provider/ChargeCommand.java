package com.agentai.paymentgateway.provider;

import com.agentai.paymentgateway.payment.domain.PaymentMethod;
import com.agentai.paymentgateway.shared.money.Money;

/** Provider-agnostic charge request. {@code orderId} is our payment id. */
public record ChargeCommand(String orderId, Money amount, PaymentMethod method) {
}
