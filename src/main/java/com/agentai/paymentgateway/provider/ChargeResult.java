package com.agentai.paymentgateway.provider;

import java.time.Instant;

/** Provider-agnostic charge result: a reference plus the payable instruction. */
public record ChargeResult(String providerRef, String vaNumber, Instant expiresAt) {
}
