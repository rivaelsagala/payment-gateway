package com.agentai.paymentgateway.webhook;

import java.time.Instant;
import java.util.UUID;

/** Provider-neutral inbound event. {@code paymentRef} is the provider reference we stored. */
public record WebhookEvent(String id, String type, String paymentRef, long amountMinor,
                           String currency, Instant paidAt) {

    public boolean isPaid() {
        return "payment.paid".equals(type);
    }

    public UUID eventId() {
        return UUID.nameUUIDFromBytes(id.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
}
