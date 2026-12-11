package com.agentai.paymentgateway.ledger.domain;

import com.agentai.paymentgateway.shared.money.MoneyCurrency;

import java.util.List;
import java.util.UUID;

/** Persistence port for the append-only journal. */
public interface LedgerRepository {

    void append(JournalEntry entry);

    boolean hasEntryForPayment(UUID paymentId);

    boolean hasEntryForRefund(UUID refundId);

    boolean hasEntry(UUID paymentId, String entryType);

    List<AccountBalance> trialBalance(MoneyCurrency currency);
}
