package com.agentai.paymentgateway.payment.domain;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Persistence port for the payment aggregate. */
public interface PaymentRepository {

    Payment save(Payment payment);

    Optional<Payment> findById(UUID id);

    Optional<Payment> findByVaNumber(String vaNumber);

    Optional<Payment> findByProviderRef(String provider, String providerRef);

    List<Payment> recent(UUID merchantId, int limit);
}
