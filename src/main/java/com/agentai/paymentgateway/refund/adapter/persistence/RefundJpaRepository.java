package com.agentai.paymentgateway.refund.adapter.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface RefundJpaRepository extends JpaRepository<RefundJpaEntity, UUID> {

    Optional<RefundJpaEntity> findByPaymentIdAndIdempotencyKey(UUID paymentId, String idempotencyKey);

    List<RefundJpaEntity> findByPaymentIdOrderByCreatedAtAsc(UUID paymentId);
}
