package com.agentai.paymentgateway.refund.domain;

import com.agentai.paymentgateway.shared.error.ApiErrorCode;
import com.agentai.paymentgateway.shared.error.ApiException;
import com.agentai.paymentgateway.shared.money.Money;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** A refund request against a captured payment. Partial refunds are first-class. */
public final class Refund {

    private final UUID id;
    private final UUID paymentId;
    private final String idempotencyKey;
    private final Money amount;
    private final boolean postSettlement;
    private final Instant createdAt;

    private RefundStatus status;
    private String providerRef;
    private Instant updatedAt;
    private long version;

    private Refund(UUID id, UUID paymentId, String idempotencyKey, Money amount,
                   RefundStatus status, String providerRef, boolean postSettlement,
                   Instant createdAt, Instant updatedAt, long version) {
        this.id = Objects.requireNonNull(id);
        this.paymentId = Objects.requireNonNull(paymentId);
        this.idempotencyKey = Objects.requireNonNull(idempotencyKey);
        this.amount = Objects.requireNonNull(amount);
        this.status = Objects.requireNonNull(status);
        this.providerRef = providerRef;
        this.postSettlement = postSettlement;
        this.createdAt = Objects.requireNonNull(createdAt);
        this.updatedAt = Objects.requireNonNull(updatedAt);
        this.version = version;
    }

    public static Refund request(UUID paymentId, String idempotencyKey, Money amount,
                                 boolean postSettlement, Instant now) {
        if (!amount.isPositive()) {
            throw new ApiException(ApiErrorCode.VALIDATION_FAILED, "refund amount must be positive");
        }
        return new Refund(UUID.randomUUID(), paymentId, idempotencyKey, amount,
                RefundStatus.REQUESTED, null, postSettlement, now, now, 0);
    }

    public static Refund rehydrate(UUID id, UUID paymentId, String idempotencyKey, Money amount,
                                   RefundStatus status, String providerRef, boolean postSettlement,
                                   Instant createdAt, Instant updatedAt, long version) {
        return new Refund(id, paymentId, idempotencyKey, amount, status, providerRef,
                postSettlement, createdAt, updatedAt, version);
    }

    public void markSucceeded(String providerRef, Instant now) {
        if (status.isFinal()) {
            throw new ApiException(ApiErrorCode.INVALID_TRANSITION,
                    "refund " + id + " is already " + status);
        }
        this.status = RefundStatus.SUCCEEDED;
        this.providerRef = providerRef;
        this.updatedAt = now;
    }

    public void markFailed(String reason, Instant now) {
        if (status.isFinal()) {
            throw new ApiException(ApiErrorCode.INVALID_TRANSITION,
                    "refund " + id + " is already " + status);
        }
        this.status = RefundStatus.FAILED;
        this.updatedAt = now;
    }

    public UUID id() {
        return id;
    }

    public UUID paymentId() {
        return paymentId;
    }

    public String idempotencyKey() {
        return idempotencyKey;
    }

    public Money amount() {
        return amount;
    }

    public RefundStatus status() {
        return status;
    }

    public String providerRef() {
        return providerRef;
    }

    public boolean postSettlement() {
        return postSettlement;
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
