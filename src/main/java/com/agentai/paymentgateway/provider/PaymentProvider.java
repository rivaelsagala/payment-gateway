package com.agentai.paymentgateway.provider;

import java.util.Optional;

/**
 * Port for a payment provider. The domain knows nothing about Midtrans, HTTP, or signatures;
 * adapters translate. Adding a provider must not change application code.
 */
public interface PaymentProvider {

    String code();

    ChargeResult charge(ChargeCommand command);

    RefundResult refund(RefundCommand command);

    Optional<ProviderStatus> fetchStatus(String providerRef);
}
