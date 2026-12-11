package com.agentai.paymentgateway;

import com.agentai.paymentgateway.support.PostgresTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SchemaTest extends PostgresTestBase {

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void flywayCreatesCoreTables() {
        List<String> tables = jdbc.queryForList(
                "select tablename from pg_tables where schemaname = 'public'", String.class);

        assertThat(tables).contains(
                "merchant", "payment", "payment_event", "idempotency_record", "refund",
                "account", "journal_entry", "journal_line", "webhook_inbox", "outbox_event",
                "settlement_report", "settlement_line", "reconciliation_run");
    }

    @Test
    void flywayAppliedAllMigrations() {
        Integer applied = jdbc.queryForObject(
                "select count(*) from flyway_schema_history where success", Integer.class);
        assertThat(applied).isGreaterThanOrEqualTo(3);
    }

    @Test
    void rejectsDuplicateIdempotencyKeyPerMerchant() {
        UUID merchantId = UUID.randomUUID();
        jdbc.update("insert into merchant (id, name, api_key_prefix, api_key_hash, status) " +
                        "values (?, ?, ?, ?, 'ACTIVE')",
                merchantId, "demo", "pre" + merchantId.toString().substring(0, 8), "hash");

        String insertPayment = "insert into payment (id, merchant_id, idempotency_key, request_hash, " +
                "amount_minor, currency, method, status, provider) " +
                "values (?, ?, 'same-key', 'hash', 100000, 'IDR', 'QRIS', 'CREATED', 'simulator')";

        jdbc.update(insertPayment, UUID.randomUUID(), merchantId);

        assertThatThrownBy(() -> jdbc.update(insertPayment, UUID.randomUUID(), merchantId))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
