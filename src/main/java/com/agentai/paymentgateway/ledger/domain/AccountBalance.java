package com.agentai.paymentgateway.ledger.domain;

/** Read model for the trial balance: raw totals plus the balance on the normal side. */
public record AccountBalance(AccountCode account, long debitMinor, long creditMinor) {

    public long netMinor() {
        return account.normalSide() == Side.DEBIT ? debitMinor - creditMinor : creditMinor - debitMinor;
    }
}
