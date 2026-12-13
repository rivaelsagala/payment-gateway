package com.agentai.paymentgateway.payment.adapter.persistence;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

interface PaymentJpaRepository extends JpaRepository<PaymentJpaEntity, UUID> {

    Optional<PaymentJpaEntity> findByVaNumber(String vaNumber);

    Optional<PaymentJpaEntity> findByProviderAndProviderRef(String provider, String providerRef);

    java.util.List<PaymentJpaEntity> findByMerchantIdOrderByCreatedAtDesc(UUID merchantId,
                                                                         Pageable pageable);
}
