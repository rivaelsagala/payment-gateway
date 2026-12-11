package com.agentai.paymentgateway.ledger.domain;

import com.agentai.paymentgateway.shared.money.Money;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JournalEntryTest {

    @Test
    void acceptsABalancedEntry() {
        JournalEntry entry = JournalEntry.of("TEST", "paid", UUID.randomUUID(), Instant.now(),
                new JournalLine(AccountCode.PROVIDER_RECEIVABLE, Side.DEBIT, Money.of(100_000, "IDR")),
                new JournalLine(AccountCode.MERCHANT_PAYABLE, Side.CREDIT, Money.of(100_000, "IDR")));

        assertThat(entry.total().amountMinor()).isEqualTo(100_000);
    }

    @Test
    void rejectsUnbalancedEntry() {
        assertThatThrownBy(() -> JournalEntry.of("TEST", "bad", UUID.randomUUID(), Instant.now(),
                new JournalLine(AccountCode.PROVIDER_RECEIVABLE, Side.DEBIT, Money.of(100_000, "IDR")),
                new JournalLine(AccountCode.MERCHANT_PAYABLE, Side.CREDIT, Money.of(99_999, "IDR"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("does not balance");
    }

    @Test
    void rejectsSingleLineAndZeroAmounts() {
        assertThatThrownBy(() -> JournalEntry.of("TEST", "one", UUID.randomUUID(), Instant.now(),
                new JournalLine(AccountCode.BANK_CASH, Side.DEBIT, Money.of(1, "IDR"))))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> new JournalLine(AccountCode.BANK_CASH, Side.DEBIT,
                Money.zero(com.agentai.paymentgateway.shared.money.MoneyCurrency.IDR)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
