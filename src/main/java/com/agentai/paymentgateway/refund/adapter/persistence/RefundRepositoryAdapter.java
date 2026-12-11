package com.agentai.paymentgateway.refund.adapter.persistence;

import com.agentai.paymentgateway.refund.domain.Refund;
import com.agentai.paymentgateway.refund.domain.RefundRepository;
import com.agentai.paymentgateway.refund.domain.RefundStatus;
import com.agentai.paymentgateway.shared.money.Money;
import com.agentai.paymentgateway.shared.money.MoneyCurrency;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class RefundRepositoryAdapter implements RefundRepository {

    private final RefundJpaRepository jpa;
    private final JdbcClient jdbc;

    public RefundRepositoryAdapter(RefundJpaRepository jpa, JdbcClient jdbc) {
        this.jpa = jpa;
        this.jdbc = jdbc;
    }

    @Override
    public Refund save(Refund refund) {
        RefundJpaEntity entity = jpa.findById(refund.id()).orElseGet(RefundJpaEntity::new);
        entity.setId(refund.id());
        entity.setPaymentId(refund.paymentId());
        entity.setIdempotencyKey(refund.idempotencyKey());
        entity.setAmountMinor(refund.amount().amountMinor());
        entity.setCurrency(refund.amount().currency().name());
        entity.setStatus(refund.status().name());
        entity.setProviderRef(refund.providerRef());
        entity.setPostSettlement(refund.postSettlement());
        entity.setCreatedAt(refund.createdAt());
        entity.setUpdatedAt(refund.updatedAt());
        jpa.saveAndFlush(entity);
        return findById(refund.id()).orElseThrow();
    }

    @Override
    public Optional<Refund> findById(UUID id) {
        return jpa.findById(id).map(this::toDomain);
    }

    @Override
    public Optional<Refund> findByPaymentAndKey(UUID paymentId, String idempotencyKey) {
        return jpa.findByPaymentIdAndIdempotencyKey(paymentId, idempotencyKey).map(this::toDomain);
    }

    @Override
    public Money totalSucceeded(UUID paymentId) {
        Long total = jdbc.sql("select coalesce(sum(amount_minor), 0) from refund " +
                        "where payment_id = ? and status = 'SUCCEEDED'")
                .param(paymentId)
                .query(Long.class)
                .single();
        String currency = jdbc.sql("select currency from payment where id = ?")
                .param(paymentId).query(String.class).optional().orElse("IDR");
        return Money.of(total == null ? 0 : total, MoneyCurrency.fromCode(currency));
    }

    @Override
    public List<Refund> listByPayment(UUID paymentId) {
        return jpa.findByPaymentIdOrderByCreatedAtAsc(paymentId).stream().map(this::toDomain).toList();
    }

    private Refund toDomain(RefundJpaEntity e) {
        return Refund.rehydrate(e.getId(), e.getPaymentId(), e.getIdempotencyKey(),
                Money.of(e.getAmountMinor(), MoneyCurrency.fromCode(e.getCurrency())),
                RefundStatus.valueOf(e.getStatus()), e.getProviderRef(), e.isPostSettlement(),
                e.getCreatedAt(), e.getUpdatedAt(), e.getVersion());
    }
}
