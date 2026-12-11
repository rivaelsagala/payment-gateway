package com.agentai.paymentgateway.refund.application;

import com.agentai.paymentgateway.ledger.application.LedgerService;
import com.agentai.paymentgateway.payment.domain.Payment;
import com.agentai.paymentgateway.payment.domain.PaymentRepository;
import com.agentai.paymentgateway.payment.domain.PaymentStatus;
import com.agentai.paymentgateway.provider.PaymentProvider;
import com.agentai.paymentgateway.provider.RefundCommand;
import com.agentai.paymentgateway.provider.RefundResult;
import com.agentai.paymentgateway.refund.domain.Refund;
import com.agentai.paymentgateway.refund.domain.RefundRepository;
import com.agentai.paymentgateway.shared.error.ApiErrorCode;
import com.agentai.paymentgateway.shared.error.ApiException;
import com.agentai.paymentgateway.shared.money.Money;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Refund flow: guard against over-refunding, ask the provider, then post the reversing journal and
 * move the payment to PARTIALLY_REFUNDED or REFUNDED. Replaying the same idempotency key returns
 * the original refund instead of creating a second one.
 */
@Service
public class RefundService {

    private final PaymentRepository payments;
    private final RefundRepository refunds;
    private final PaymentProvider provider;
    private final LedgerService ledger;

    public RefundService(PaymentRepository payments, RefundRepository refunds,
                         PaymentProvider provider, LedgerService ledger) {
        this.payments = payments;
        this.refunds = refunds;
        this.provider = provider;
        this.ledger = ledger;
    }

    @Transactional
    public RefundView refund(UUID merchantId, UUID paymentId, String idempotencyKey,
                             Long requestedAmountMinor) {
        Payment payment = payments.findById(paymentId)
                .filter(p -> p.merchantId().equals(merchantId))
                .orElseThrow(() -> new ApiException(ApiErrorCode.PAYMENT_NOT_FOUND,
                        "payment " + paymentId + " not found"));

        var existing = refunds.findByPaymentAndKey(paymentId, idempotencyKey);
        if (existing.isPresent()) {
            Refund refund = existing.get();
            if (requestedAmountMinor != null
                    && refund.amount().amountMinor() != requestedAmountMinor) {
                throw new ApiException(ApiErrorCode.IDEMPOTENCY_CONFLICT,
                        "idempotency key was already used for a different refund amount");
            }
            return RefundView.from(refund);
        }

        if (!payment.status().allowsRefund()) {
            throw new ApiException(ApiErrorCode.INVALID_TRANSITION,
                    "payment " + paymentId + " in status " + payment.status() + " cannot be refunded");
        }

        Money alreadyRefunded = refunds.totalSucceeded(paymentId);
        Money remaining = payment.amount().minus(alreadyRefunded);
        Money requested = requestedAmountMinor == null
                ? remaining
                : Money.of(requestedAmountMinor, payment.amount().currency());

        if (!requested.isPositive()) {
            throw new ApiException(ApiErrorCode.REFUND_EXCEEDS_CAPTURE,
                    "nothing left to refund on payment " + paymentId);
        }
        if (requested.isGreaterThan(remaining)) {
            throw new ApiException(ApiErrorCode.REFUND_EXCEEDS_CAPTURE,
                    "refund " + requested.amountMinor() + " exceeds remaining "
                            + remaining.amountMinor());
        }

        Instant now = Instant.now();
        boolean postSettlement = payment.status() == PaymentStatus.SETTLED;
        Refund refund = Refund.request(paymentId, idempotencyKey, requested, postSettlement, now);
        refund = refunds.save(refund);

        RefundResult result = provider.refund(new RefundCommand(
                payment.providerRef(), refund.id().toString(), requested));
        refund.markSucceeded(result.providerRef(), now);
        refund = refunds.save(refund);

        payment.applyRefund(alreadyRefunded.plus(requested), now);
        Payment savedPayment = payments.save(payment);
        ledger.postRefund(savedPayment, refund, now);

        return RefundView.from(refund);
    }

    @Transactional(readOnly = true)
    public List<RefundView> list(UUID merchantId, UUID paymentId) {
        payments.findById(paymentId)
                .filter(p -> p.merchantId().equals(merchantId))
                .orElseThrow(() -> new ApiException(ApiErrorCode.PAYMENT_NOT_FOUND,
                        "payment " + paymentId + " not found"));
        return refunds.listByPayment(paymentId).stream().map(RefundView::from).toList();
    }
}
