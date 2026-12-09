package com.agentai.paymentgateway.payment;

import com.agentai.paymentgateway.support.PostgresTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
class LedgerPostingIT extends PostgresTestBase {

    static final String API_KEY = "sk_demo_merchant_key";
    static final String DEMO_MERCHANT = "00000000-0000-0000-0000-000000000001";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    private String createPayment(String key) throws Exception {
        MvcResult result = mvc.perform(post("/v1/payments")
                        .header("X-API-Key", API_KEY).header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amountMinor\":100000,\"currency\":\"IDR\",\"method\":\"VA_BCA\"}"))
                .andExpect(status().isCreated()).andReturn();
        return com.jayway.jsonpath.JsonPath.read(result.getResponse().getContentAsString(), "$.vaNumber");
    }

    @Test
    void payingMarksPaidAndPostsABalancedJournal() throws Exception {
        String va = createPayment("key-" + UUID.randomUUID());

        mvc.perform(post("/v1/simulator/pay/" + va))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAID"));

        UUID paymentId = jdbc.sql("select id from payment where va_number = ?").param(va)
                .query(UUID.class).single();

        Integer entries = jdbc.sql("select count(*) from journal_entry where payment_id = ?")
                .param(paymentId).query(Integer.class).single();
        assertThat(entries).isEqualTo(1);

        long debits = jdbc.sql("select coalesce(sum(l.amount_minor),0) from journal_line l " +
                        "join journal_entry e on e.id = l.entry_id " +
                        "where e.payment_id = ? and l.side = 'DEBIT'")
                .param(paymentId).query(Long.class).single();
        long credits = jdbc.sql("select coalesce(sum(l.amount_minor),0) from journal_line l " +
                        "join journal_entry e on e.id = l.entry_id " +
                        "where e.payment_id = ? and l.side = 'CREDIT'")
                .param(paymentId).query(Long.class).single();
        assertThat(debits).isEqualTo(100_000);
        assertThat(credits).isEqualTo(debits);

        mvc.perform(get("/v1/ledger/trial-balance").header("X-API-Key", API_KEY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balanced").value(true));
    }

    @Test
    void secondPaymentCallbackPostsNothingNew() throws Exception {
        String va = createPayment("key-" + UUID.randomUUID());
        mvc.perform(post("/v1/simulator/pay/" + va)).andExpect(status().isOk());

        UUID paymentId = jdbc.sql("select id from payment where va_number = ?").param(va)
                .query(UUID.class).single();

        mvc.perform(post("/v1/simulator/pay/" + va))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAID"));

        Integer entries = jdbc.sql("select count(*) from journal_entry where payment_id = ?")
                .param(paymentId).query(Integer.class).single();
        assertThat(entries).isEqualTo(1);
    }

    @Test
    void expiredPaymentNeverBecomesPaid() throws Exception {
        String va = "88" + String.format("%012d", Math.abs(UUID.randomUUID().hashCode()) % 1_000_000_000_000L);
        UUID paymentId = UUID.randomUUID();
        jdbc.sql("insert into payment (id, merchant_id, idempotency_key, request_hash, amount_minor, " +
                        "currency, method, status, provider, provider_ref, va_number, expires_at) " +
                        "values (?, ?, ?, 'hash', 50000, 'IDR', 'QRIS', 'PENDING', 'simulator', 'SIM-X', ?, ?)")
                .params(paymentId, UUID.fromString(DEMO_MERCHANT), "exp-" + paymentId, va,
                        OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(60))
                .update();

        mvc.perform(post("/v1/simulator/pay/" + va))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("EXPIRED"));

        Integer entries = jdbc.sql("select count(*) from journal_entry where payment_id = ?")
                .param(paymentId).query(Integer.class).single();
        assertThat(entries).isZero();
    }
}
