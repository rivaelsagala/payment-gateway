package com.agentai.paymentgateway.ledger.domain;

import com.agentai.paymentgateway.shared.money.Money;
import com.agentai.paymentgateway.shared.money.MoneyCurrency;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A balanced set of journal lines. The constructor refuses anything that does not balance —
 * double-entry is enforced by the type, not by convention.
 */
public record JournalEntry(UUID id, String description, UUID paymentId, UUID refundId,
                           String entryType, Instant occurredAt, List<JournalLine> lines) {

    public JournalEntry {
        if (lines == null || lines.size() < 2) {
            throw new IllegalArgumentException("a journal entry needs at least two lines");
        }
        lines = List.copyOf(lines);
        MoneyCurrency currency = lines.getFirst().amount().currency();
        long debits = 0;
        long credits = 0;
        for (JournalLine line : lines) {
            if (line.amount().currency() != currency) {
                throw new IllegalArgumentException("mixed currencies in one journal entry");
            }
            if (line.side() == Side.DEBIT) {
                debits = Math.addExact(debits, line.amount().amountMinor());
            } else {
                credits = Math.addExact(credits, line.amount().amountMinor());
            }
        }
        if (debits != credits) {
            throw new IllegalArgumentException(
                    "journal entry does not balance: debits=" + debits + " credits=" + credits);
        }
    }

    public static JournalEntry of(String entryType, String description, UUID paymentId,
                                  Instant occurredAt, JournalLine... lines) {
        return new JournalEntry(UUID.randomUUID(), description, paymentId, null, entryType,
                occurredAt, List.of(lines));
    }

    public Money total() {
        long total = lines.stream()
                .filter(l -> l.side() == Side.DEBIT)
                .mapToLong(l -> l.amount().amountMinor())
                .sum();
        return Money.of(total, lines.getFirst().amount().currency());
    }
}
