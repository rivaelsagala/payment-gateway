package com.agentai.paymentgateway.ledger.domain;

import com.agentai.paymentgateway.shared.money.Money;

public record JournalLine(AccountCode account, Side side, Money amount) {

    public JournalLine {
        if (amount == null || !amount.isPositive()) {
            throw new IllegalArgumentException("journal line amount must be positive");
        }
    }
}
