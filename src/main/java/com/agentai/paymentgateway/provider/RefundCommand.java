package com.agentai.paymentgateway.provider;

import com.agentai.paymentgateway.shared.money.Money;

/** Provider-agnostic refund request. {@code refundId} is our refund id. */
public record RefundCommand(String paymentRef, String refundId, Money amount) {
}
