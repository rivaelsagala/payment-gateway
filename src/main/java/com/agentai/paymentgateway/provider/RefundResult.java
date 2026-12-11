package com.agentai.paymentgateway.provider;

/** Provider acknowledgement of a refund. */
public record RefundResult(String providerRef, boolean accepted) {
}
