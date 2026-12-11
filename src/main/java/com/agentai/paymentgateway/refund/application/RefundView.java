package com.agentai.paymentgateway.refund.application;

import com.agentai.paymentgateway.refund.domain.Refund;
import com.agentai.paymentgateway.refund.domain.RefundStatus;

import java.time.Instant;
import java.util.UUID;

public record RefundView(UUID id, UUID paymentId, long amountMinor, String currency,
                         RefundStatus status, String providerRef, boolean postSettlement,
                         Instant createdAt) {

    public static RefundView from(Refund refund) {
        return new RefundView(refund.id(), refund.paymentId(), refund.amount().amountMinor(),
                refund.amount().currency().name(), refund.status(), refund.providerRef(),
                refund.postSettlement(), refund.createdAt());
    }
}
