package com.agentai.paymentgateway.refund.domain;

import com.agentai.paymentgateway.shared.money.Money;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RefundRepository {

    Refund save(Refund refund);

    Optional<Refund> findById(UUID id);

    Optional<Refund> findByPaymentAndKey(UUID paymentId, String idempotencyKey);

    Money totalSucceeded(UUID paymentId);

    List<Refund> listByPayment(UUID paymentId);
}
