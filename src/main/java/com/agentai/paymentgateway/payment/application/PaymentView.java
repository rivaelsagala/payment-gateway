package com.agentai.paymentgateway.payment.application;

import com.agentai.paymentgateway.payment.domain.Payment;
import com.agentai.paymentgateway.payment.domain.PaymentMethod;
import com.agentai.paymentgateway.payment.domain.PaymentStatus;

import java.time.Instant;
import java.util.UUID;

/** Stable read model returned by the API and replayed from the idempotency record. */
public record PaymentView(UUID id, PaymentStatus status, long amountMinor, String currency,
                          PaymentMethod method, String provider, String providerRef,
                          String vaNumber, Instant expiresAt, Instant createdAt) {

    public static PaymentView from(Payment payment) {
        return new PaymentView(payment.id(), payment.status(), payment.amount().amountMinor(),
                payment.amount().currency().name(), payment.method(), payment.provider(),
                payment.providerRef(), payment.vaNumber(), payment.expiresAt(), payment.createdAt());
    }
}
