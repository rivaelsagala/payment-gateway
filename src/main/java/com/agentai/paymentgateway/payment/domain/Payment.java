package com.agentai.paymentgateway.payment.domain;

import com.agentai.paymentgateway.shared.error.ApiErrorCode;
import com.agentai.paymentgateway.shared.error.ApiException;
import com.agentai.paymentgateway.shared.money.Money;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Payment aggregate. All status changes go through {@link #transitionTo}, which refuses any
 * transition the state machine does not allow.
 */
public final class Payment {

    private final UUID id;
    private final UUID merchantId;
    private final String idempotencyKey;
    private final String requestHash;
    private final Money amount;
    private final PaymentMethod method;
    private final String provider;
    private final Instant expiresAt;
    private final Instant createdAt;

    private PaymentStatus status;
    private String providerRef;
    private String vaNumber;
    private Instant updatedAt;
    private long version;

    private Payment(UUID id, UUID merchantId, String idempotencyKey, String requestHash,
                    Money amount, PaymentMethod method, String provider, PaymentStatus status,
                    String providerRef, String vaNumber, Instant expiresAt, Instant createdAt,
                    Instant updatedAt, long version) {
        this.id = Objects.requireNonNull(id);
        this.merchantId = Objects.requireNonNull(merchantId);
        this.idempotencyKey = Objects.requireNonNull(idempotencyKey);
        this.requestHash = Objects.requireNonNull(requestHash);
        this.amount = Objects.requireNonNull(amount);
        this.method = Objects.requireNonNull(method);
        this.provider = Objects.requireNonNull(provider);
        this.status = Objects.requireNonNull(status);
        this.providerRef = providerRef;
        this.vaNumber = vaNumber;
        this.expiresAt = expiresAt;
        this.createdAt = Objects.requireNonNull(createdAt);
        this.updatedAt = Objects.requireNonNull(updatedAt);
        this.version = version;
    }

    public static Payment create(UUID merchantId, String idempotencyKey, String requestHash,
                                 Money amount, PaymentMethod method, String provider,
                                 Instant expiresAt, Instant now) {
        if (!amount.isPositive()) {
            throw new ApiException(ApiErrorCode.VALIDATION_FAILED, "amount must be greater than zero");
        }
        return new Payment(UUID.randomUUID(), merchantId, idempotencyKey, requestHash, amount, method,
                provider, PaymentStatus.CREATED, null, null, expiresAt, now, now, 0);
    }

    public static Payment rehydrate(UUID id, UUID merchantId, String idempotencyKey,
                                    String requestHash, Money amount, PaymentMethod method,
                                    String provider, PaymentStatus status, String providerRef,
                                    String vaNumber, Instant expiresAt, Instant createdAt,
                                    Instant updatedAt, long version) {
        return new Payment(id, merchantId, idempotencyKey, requestHash, amount, method, provider,
                status, providerRef, vaNumber, expiresAt, createdAt, updatedAt, version);
    }

    /** Charge accepted by the provider: we now have a payable instruction. */
    public void markPending(String providerRef, String vaNumber, Instant now) {
        transitionTo(PaymentStatus.PENDING, now);
        this.providerRef = Objects.requireNonNull(providerRef);
        this.vaNumber = vaNumber;
    }

    /** Money arrived (verified webhook or simulator callback). */
    public void markPaid(Instant now) {
        transitionTo(PaymentStatus.PAID, now);
    }

    /**
     * Applies a successful refund: the payment becomes PARTIALLY_REFUNDED, or REFUNDED when the
     * whole captured amount is returned. Refunding more than captured is refused.
     */
    public void applyRefund(Money totalRefunded, Instant now) {
        if (totalRefunded.currency() != amount.currency()) {
            throw new ApiException(ApiErrorCode.VALIDATION_FAILED, "refund currency mismatch");
        }
        if (totalRefunded.isGreaterThan(amount)) {
            throw new ApiException(ApiErrorCode.REFUND_EXCEEDS_CAPTURE,
                    "refund total " + totalRefunded.amountMinor()
                            + " exceeds captured " + amount.amountMinor());
        }
        PaymentStatus next = totalRefunded.amountMinor() == amount.amountMinor()
                ? PaymentStatus.REFUNDED
                : PaymentStatus.PARTIALLY_REFUNDED;
        transitionTo(next, now);
    }

    /** Provider settled the capture into our bank account. */
    public void markSettled(Instant now) {
        transitionTo(PaymentStatus.SETTLED, now);
    }

    public void markFailed(Instant now) {
        transitionTo(PaymentStatus.FAILED, now);
    }

    public void expire(Instant now) {
        transitionTo(PaymentStatus.EXPIRED, now);
    }

    private void transitionTo(PaymentStatus next, Instant now) {
        if (status == next && next == PaymentStatus.PARTIALLY_REFUNDED) {
            updatedAt = now;
            return;
        }
        if (!status.allows(next)) {
            throw new ApiException(ApiErrorCode.INVALID_TRANSITION,
                    "payment " + id + " cannot move from " + status + " to " + next);
        }
        this.status = next;
        this.updatedAt = now;
    }

    public UUID id() {
        return id;
    }

    public UUID merchantId() {
        return merchantId;
    }

    public String idempotencyKey() {
        return idempotencyKey;
    }

    public String requestHash() {
        return requestHash;
    }

    public Money amount() {
        return amount;
    }

    public PaymentMethod method() {
        return method;
    }

    public String provider() {
        return provider;
    }

    public PaymentStatus status() {
        return status;
    }

    public String providerRef() {
        return providerRef;
    }

    public String vaNumber() {
        return vaNumber;
    }

    public Instant expiresAt() {
        return expiresAt;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Instant updatedAt() {
        return updatedAt;
    }

    public long version() {
        return version;
    }
}
