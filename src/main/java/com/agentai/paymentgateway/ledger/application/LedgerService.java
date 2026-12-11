package com.agentai.paymentgateway.ledger.application;

import com.agentai.paymentgateway.ledger.domain.AccountCode;
import com.agentai.paymentgateway.ledger.domain.JournalEntry;
import com.agentai.paymentgateway.ledger.domain.JournalLine;
import com.agentai.paymentgateway.ledger.domain.LedgerRepository;
import com.agentai.paymentgateway.ledger.domain.Side;
import com.agentai.paymentgateway.payment.domain.Payment;
import com.agentai.paymentgateway.refund.domain.Refund;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * Posting rules. One method per business event so the accounting stays explicit and reviewable.
 */
@Service
public class LedgerService {

    private final LedgerRepository ledger;

    public LedgerService(LedgerRepository ledger) {
        this.ledger = ledger;
    }

    /**
     * Money arrived at the provider: we hold a receivable and owe the merchant.
     * DR PROVIDER_RECEIVABLE / CR MERCHANT_PAYABLE. Idempotent per payment.
     */
    @Transactional
    public void postPaid(Payment payment, Instant occurredAt) {
        if (ledger.hasEntryForPayment(payment.id())) {
            return;
        }
        JournalEntry entry = JournalEntry.of(
                "payment " + payment.id() + " paid",
                payment.id(),
                occurredAt,
                new JournalLine(AccountCode.PROVIDER_RECEIVABLE, Side.DEBIT, payment.amount()),
                new JournalLine(AccountCode.MERCHANT_PAYABLE, Side.CREDIT, payment.amount()));
        ledger.append(entry);
    }

    /**
     * Refund reverses the capture. Before settlement the money never reached us:
     * DR MERCHANT_PAYABLE / CR PROVIDER_RECEIVABLE. After settlement we already hold the cash:
     * DR MERCHANT_RECEIVABLE / CR BANK_CASH. Idempotent per refund.
     */
    @Transactional
    public void postRefund(Payment payment, Refund refund, Instant occurredAt) {
        if (ledger.hasEntryForRefund(refund.id())) {
            return;
        }
        AccountCode debit = refund.postSettlement()
                ? AccountCode.MERCHANT_RECEIVABLE
                : AccountCode.MERCHANT_PAYABLE;
        AccountCode credit = refund.postSettlement()
                ? AccountCode.BANK_CASH
                : AccountCode.PROVIDER_RECEIVABLE;

        JournalEntry entry = new JournalEntry(
                java.util.UUID.randomUUID(),
                "refund " + refund.id() + " for payment " + payment.id(),
                payment.id(),
                refund.id(),
                occurredAt,
                java.util.List.of(
                        new JournalLine(debit, Side.DEBIT, refund.amount()),
                        new JournalLine(credit, Side.CREDIT, refund.amount())));
        ledger.append(entry);
    }
}
