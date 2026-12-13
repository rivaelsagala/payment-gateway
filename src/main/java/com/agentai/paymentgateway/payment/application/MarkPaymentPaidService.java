package com.agentai.paymentgateway.payment.application;

import com.agentai.paymentgateway.ledger.application.LedgerService;
import com.agentai.paymentgateway.notify.OutboxStore;
import com.agentai.paymentgateway.payment.domain.Payment;
import com.agentai.paymentgateway.payment.domain.PaymentRepository;
import com.agentai.paymentgateway.payment.domain.PaymentStatus;
import com.agentai.paymentgateway.shared.error.ApiErrorCode;
import com.agentai.paymentgateway.shared.error.ApiException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Map;

import tools.jackson.databind.ObjectMapper;

/**
 * Drives a payment to PAID and posts the ledger entry in the same transaction.
 * Safe to call twice: a PAID payment is returned unchanged and the ledger refuses a second entry.
 */
@Service
public class MarkPaymentPaidService {

    private final PaymentRepository payments;
    private final LedgerService ledger;
    private final OutboxStore outbox;
    private final ObjectMapper objectMapper;

    public MarkPaymentPaidService(PaymentRepository payments, LedgerService ledger,
                                  OutboxStore outbox, ObjectMapper objectMapper) {
        this.payments = payments;
        this.ledger = ledger;
        this.outbox = outbox;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public PaymentView markPaidByVa(String vaNumber) {
        Payment payment = payments.findByVaNumber(vaNumber)
                .orElseThrow(() -> new ApiException(ApiErrorCode.PAYMENT_NOT_FOUND,
                        "no payment for virtual account " + vaNumber));
        return settle(payment);
    }

    /** Paid notification keyed by the provider's reference (Midtrans sends order_id). */
    @Transactional
    public PaymentView markPaidByProviderRef(String provider, String providerRef) {
        Payment payment = payments.findByProviderRef(provider, providerRef)
                .orElseThrow(() -> new ApiException(ApiErrorCode.PAYMENT_NOT_FOUND,
                        "no payment for " + provider + " reference " + providerRef));
        return settle(payment);
    }

    private PaymentView settle(Payment payment) {
        Instant now = Instant.now();
        if (payment.status() == PaymentStatus.PAID) {
            return PaymentView.from(payment);
        }
        if (payment.status() == PaymentStatus.PENDING && payment.expiresAt() != null
                && now.isAfter(payment.expiresAt())) {
            payment.expire(now);
            return PaymentView.from(payments.save(payment));
        }
        payment.markPaid(now);
        Payment saved = payments.save(payment);
        ledger.postPaid(saved, now);
        enqueuePaidEvent(saved, now);
        return PaymentView.from(saved);
    }

    private void enqueuePaidEvent(Payment payment, Instant occurredAt) {
        String payload = objectMapper.writeValueAsString(Map.of(
                "event", "payment.paid",
                "paymentId", payment.id().toString(),
                "merchantId", payment.merchantId().toString(),
                "amountMinor", payment.amount().amountMinor(),
                "currency", payment.amount().currency().name(),
                "status", payment.status().name(),
                "occurredAt", occurredAt.toString()));
        outbox.enqueue("payment.paid", payment.id(), payload);
    }
}
