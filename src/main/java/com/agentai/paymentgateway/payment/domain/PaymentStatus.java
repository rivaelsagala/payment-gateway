package com.agentai.paymentgateway.payment.domain;

import java.util.EnumSet;
import java.util.Set;

/** Payment lifecycle. Transitions are data, not scattered if-chains. */
public enum PaymentStatus {

    CREATED,
    PENDING,
    PAID,
    SETTLED,
    EXPIRED,
    FAILED,
    PARTIALLY_REFUNDED,
    REFUNDED;

    public boolean allows(PaymentStatus next) {
        return switch (this) {
            case CREATED -> EnumSet.of(PENDING, EXPIRED, FAILED).contains(next);
            case PENDING -> EnumSet.of(PAID, EXPIRED, FAILED).contains(next);
            case PAID -> EnumSet.of(SETTLED, PARTIALLY_REFUNDED, REFUNDED).contains(next);
            case SETTLED -> EnumSet.of(PARTIALLY_REFUNDED, REFUNDED).contains(next);
            case PARTIALLY_REFUNDED -> EnumSet.of(PARTIALLY_REFUNDED, REFUNDED).contains(next);
            case EXPIRED, FAILED, REFUNDED -> false;
        };
    }

    public boolean allowsRefund() {
        return this == PAID || this == SETTLED || this == PARTIALLY_REFUNDED;
    }

    public boolean isTerminal() {
        return this == EXPIRED || this == FAILED || this == REFUNDED;
    }

    public Set<PaymentStatus> allowedNext() {
        return EnumSet.allOf(PaymentStatus.class).stream()
                .filter(this::allows)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
    }
}
