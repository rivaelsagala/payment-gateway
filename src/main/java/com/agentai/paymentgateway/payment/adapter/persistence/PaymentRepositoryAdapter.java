package com.agentai.paymentgateway.payment.adapter.persistence;

import com.agentai.paymentgateway.payment.domain.Payment;
import com.agentai.paymentgateway.payment.domain.PaymentMethod;
import com.agentai.paymentgateway.payment.domain.PaymentRepository;
import com.agentai.paymentgateway.payment.domain.PaymentStatus;
import com.agentai.paymentgateway.shared.money.Money;
import com.agentai.paymentgateway.shared.money.MoneyCurrency;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class PaymentRepositoryAdapter implements PaymentRepository {

    private final PaymentJpaRepository jpa;

    public PaymentRepositoryAdapter(PaymentJpaRepository jpa) {
        this.jpa = jpa;
    }

    @Override
    public Payment save(Payment payment) {
        PaymentJpaEntity entity = jpa.findById(payment.id()).orElseGet(PaymentJpaEntity::new);
        entity.setId(payment.id());
        entity.setMerchantId(payment.merchantId());
        entity.setIdempotencyKey(payment.idempotencyKey());
        entity.setRequestHash(payment.requestHash());
        entity.setAmountMinor(payment.amount().amountMinor());
        entity.setCurrency(payment.amount().currency().name());
        entity.setMethod(payment.method().name());
        entity.setStatus(payment.status().name());
        entity.setProvider(payment.provider());
        entity.setProviderRef(payment.providerRef());
        entity.setVaNumber(payment.vaNumber());
        entity.setExpiresAt(payment.expiresAt());
        entity.setCreatedAt(payment.createdAt());
        entity.setUpdatedAt(payment.updatedAt());
        jpa.saveAndFlush(entity);
        return findById(payment.id()).orElseThrow();
    }

    @Override
    public Optional<Payment> findById(UUID id) {
        return jpa.findById(id).map(this::toDomain);
    }

    @Override
    public Optional<Payment> findByVaNumber(String vaNumber) {
        return jpa.findByVaNumber(vaNumber).map(this::toDomain);
    }

    @Override
    public Optional<Payment> findByProviderRef(String provider, String providerRef) {
        return jpa.findByProviderAndProviderRef(provider, providerRef).map(this::toDomain);
    }

    @Override
    public List<Payment> recent(UUID merchantId, int limit) {
        return jpa.findByMerchantIdOrderByCreatedAtDesc(merchantId, PageRequest.of(0, limit))
                .stream().map(this::toDomain).toList();
    }

    private Payment toDomain(PaymentJpaEntity e) {
        return Payment.rehydrate(
                e.getId(), e.getMerchantId(), e.getIdempotencyKey(), e.getRequestHash(),
                Money.of(e.getAmountMinor(), MoneyCurrency.valueOf(e.getCurrency())),
                PaymentMethod.valueOf(e.getMethod()), e.getProvider(),
                PaymentStatus.valueOf(e.getStatus()), e.getProviderRef(), e.getVaNumber(),
                e.getExpiresAt(), e.getCreatedAt(), e.getUpdatedAt(), e.getVersion());
    }
}
