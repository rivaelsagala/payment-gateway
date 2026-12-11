package com.agentai.paymentgateway.ledger.adapter.persistence;

import com.agentai.paymentgateway.ledger.domain.AccountBalance;
import com.agentai.paymentgateway.ledger.domain.AccountCode;
import com.agentai.paymentgateway.ledger.domain.JournalEntry;
import com.agentai.paymentgateway.ledger.domain.JournalLine;
import com.agentai.paymentgateway.ledger.domain.LedgerRepository;
import com.agentai.paymentgateway.shared.money.MoneyCurrency;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Append-only journal adapter. Accounts are resolved by (code, currency) so a payment can never
 * post into another currency's account.
 */
@Repository
public class JdbcLedgerRepository implements LedgerRepository {

    private final JdbcClient jdbc;

    public JdbcLedgerRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void append(JournalEntry entry) {
        jdbc.sql("insert into journal_entry (id, description, payment_id, refund_id, entry_type, " +
                        "external_ref, occurred_at) values (?, ?, ?, ?, ?, null, ?)")
                .params(entry.id(), entry.description(), entry.paymentId(), entry.refundId(),
                        entry.entryType(),
                        OffsetDateTime.ofInstant(entry.occurredAt(), ZoneOffset.UTC))
                .update();

        for (JournalLine line : entry.lines()) {
            UUID accountId = accountId(line.account(), line.amount().currency());
            jdbc.sql("insert into journal_line (entry_id, account_id, side, amount_minor, currency) " +
                            "values (?, ?, ?, ?, ?)")
                    .params(entry.id(), accountId, line.side().name(), line.amount().amountMinor(),
                            line.amount().currency().name())
                    .update();
        }
    }

    @Override
    public boolean hasEntryForPayment(UUID paymentId) {
        Integer count = jdbc.sql("select count(*) from journal_entry where payment_id = ? " +
                        "and entry_type = 'PAYMENT_PAID'")
                .param(paymentId)
                .query(Integer.class)
                .single();
        return count != null && count > 0;
    }

    @Override
    public boolean hasEntryForRefund(UUID refundId) {
        Integer count = jdbc.sql("select count(*) from journal_entry where refund_id = ? " +
                        "and entry_type = 'REFUND'")
                .param(refundId)
                .query(Integer.class)
                .single();
        return count != null && count > 0;
    }

    @Override
    public boolean hasEntry(UUID paymentId, String entryType) {
        Integer count = jdbc.sql("select count(*) from journal_entry " +
                        "where payment_id = ? and entry_type = ?")
                .params(paymentId, entryType)
                .query(Integer.class)
                .single();
        return count != null && count > 0;
    }

    @Override
    public List<AccountBalance> trialBalance(MoneyCurrency currency) {
        List<Map<String, Object>> rows = jdbc.sql("""
                        select a.code,
                               coalesce(sum(case when l.side = 'DEBIT' then l.amount_minor end), 0) as debits,
                               coalesce(sum(case when l.side = 'CREDIT' then l.amount_minor end), 0) as credits
                        from account a
                        left join journal_line l on l.account_id = a.id
                        where a.currency = :currency
                        group by a.code
                        order by a.code
                        """)
                .param("currency", currency.name())
                .query()
                .listOfRows();

        List<AccountBalance> balances = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            balances.add(new AccountBalance(
                    AccountCode.valueOf((String) row.get("code")),
                    ((Number) row.get("debits")).longValue(),
                    ((Number) row.get("credits")).longValue()));
        }
        return balances;
    }

    private UUID accountId(AccountCode code, MoneyCurrency currency) {
        return jdbc.sql("select id from account where code = ? and currency = ?")
                .params(code.name(), currency.name())
                .query(UUID.class)
                .optional()
                .orElseThrow(() -> new IllegalStateException(
                        "missing account " + code + " for " + currency));
    }
}
