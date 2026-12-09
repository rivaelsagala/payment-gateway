package com.agentai.paymentgateway.payment.application;

import com.agentai.paymentgateway.ledger.application.LedgerService;
import com.agentai.paymentgateway.payment.domain.Payment;
import com.agentai.paymentgateway.payment.domain.PaymentRepository;
import com.agentai.paymentgateway.payment.domain.PaymentStatus;
import com.agentai.paymentgateway.shared.error.ApiErrorCode;
import com.agentai.paymentgateway.shared.error.ApiException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * Drives a payment to PAID and posts the ledger entry in the same transaction.
 * Safe to call twice: a PAID payment is returned unchanged and the ledger refuses a second entry.
 */
@Service
public class MarkPaymentPaidService {

    private final PaymentRepository payments;
    private final LedgerService ledger;

    public MarkPaymentPaidService(PaymentRepository payments, LedgerService ledger) {
        this.payments = payments;
        this.ledger = ledger;
    }

    @Transactional
    public PaymentView markPaidByVa(String vaNumber) {
        Payment payment = payments.findByVaNumber(vaNumber)
                .orElseThrow(() -> new ApiException(ApiErrorCode.PAYMENT_NOT_FOUND,
                        "no payment for virtual account " + vaNumber));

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
        return PaymentView.from(saved);
    }
}
