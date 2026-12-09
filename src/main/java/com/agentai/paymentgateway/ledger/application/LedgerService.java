package com.agentai.paymentgateway.ledger.application;

import com.agentai.paymentgateway.ledger.domain.AccountCode;
import com.agentai.paymentgateway.ledger.domain.JournalEntry;
import com.agentai.paymentgateway.ledger.domain.JournalLine;
import com.agentai.paymentgateway.ledger.domain.LedgerRepository;
import com.agentai.paymentgateway.ledger.domain.Side;
import com.agentai.paymentgateway.payment.domain.Payment;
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
}
