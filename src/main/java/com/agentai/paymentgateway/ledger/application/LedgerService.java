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

import com.agentai.paymentgateway.shared.money.Money;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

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
                "PAYMENT_PAID",
                "payment " + payment.id() + " paid",
                payment.id(),
                occurredAt,
                new JournalLine(AccountCode.PROVIDER_RECEIVABLE, Side.DEBIT, payment.amount()),
                new JournalLine(AccountCode.MERCHANT_PAYABLE, Side.CREDIT, payment.amount()));
        ledger.append(entry);
    }

    /**
     * Provider settled a capture: cash arrives net of the provider fee, the receivable clears and
     * the merchant's payable drops by the fee we passed through. Idempotent per payment.
     */
    @Transactional
    public void postSettlement(Payment payment, Money gross, Money fee, Instant occurredAt) {
        if (ledger.hasEntry(payment.id(), "SETTLEMENT")) {
            return;
        }
        Money net = gross.minus(fee);
        List<JournalLine> lines = new java.util.ArrayList<>();
        lines.add(new JournalLine(AccountCode.BANK_CASH, Side.DEBIT, net));
        if (fee.isPositive()) {
            lines.add(new JournalLine(AccountCode.MERCHANT_PAYABLE, Side.DEBIT, fee));
        }
        lines.add(new JournalLine(AccountCode.PROVIDER_RECEIVABLE, Side.CREDIT, gross));
        ledger.append(new JournalEntry(UUID.randomUUID(),
                "settlement for payment " + payment.id(), payment.id(), null, "SETTLEMENT",
                occurredAt, List.copyOf(lines)));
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
                "REFUND",
                occurredAt,
                java.util.List.of(
                        new JournalLine(debit, Side.DEBIT, refund.amount()),
                        new JournalLine(credit, Side.CREDIT, refund.amount())));
        ledger.append(entry);
    }
}
