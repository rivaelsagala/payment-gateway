package com.agentai.paymentgateway.provider;

import java.time.Instant;
import java.util.Optional;

/** Authoritative status of a charge at the provider. */
public record ProviderStatus(String providerRef, boolean paid, Instant paidAt) {

    public Optional<Instant> paidAtOrEmpty() {
        return Optional.ofNullable(paidAt);
    }
}
