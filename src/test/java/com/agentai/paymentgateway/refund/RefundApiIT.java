package com.agentai.paymentgateway.refund;

import com.agentai.paymentgateway.support.PostgresTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
class RefundApiIT extends PostgresTestBase {

    static final String API_KEY = "sk_demo_merchant_key";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    private record Paid(String paymentId, String vaNumber) {
    }

    private Paid createPaidPayment(long amountMinor) throws Exception {
        MvcResult created = mvc.perform(post("/v1/payments")
                        .header("X-API-Key", API_KEY).header("Idempotency-Key", "rf-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amountMinor\":" + amountMinor
                                + ",\"currency\":\"IDR\",\"method\":\"VA_BCA\"}"))
                .andExpect(status().isCreated()).andReturn();
        String body = created.getResponse().getContentAsString();
        String paymentId = com.jayway.jsonpath.JsonPath.read(body, "$.id");
        String va = com.jayway.jsonpath.JsonPath.read(body, "$.vaNumber");
        mvc.perform(post("/v1/simulator/pay/" + va)).andExpect(status().isOk());
        return new Paid(paymentId, va);
    }

    private org.springframework.test.web.servlet.ResultActions refund(String paymentId, String key,
                                                                     Long amountMinor) throws Exception {
        String body = amountMinor == null ? "{}" : "{\"amountMinor\":" + amountMinor + "}";
        return mvc.perform(post("/v1/payments/" + paymentId + "/refunds")
                .header("X-API-Key", API_KEY)
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    @Test
    void fullRefundMarksPaymentRefundedAndBalancesLedger() throws Exception {
        Paid paid = createPaidPayment(100_000);

        refund(paid.paymentId(), "rf-full-" + UUID.randomUUID(), null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.amountMinor").value(100_000));

        mvc.perform(get("/v1/payments/" + paid.paymentId()).header("X-API-Key", API_KEY))
                .andExpect(jsonPath("$.status").value("REFUNDED"));

        UUID refundId = jdbc.sql("select id from refund where payment_id = ?")
                .param(UUID.fromString(paid.paymentId())).query(UUID.class).single();
        List<Map<String, Object>> lines = jdbc.sql("""
                        select a.code, l.side, l.amount_minor
                        from journal_line l
                        join journal_entry e on e.id = l.entry_id
                        join account a on a.id = l.account_id
                        where e.refund_id = ?
                        """).param(refundId).query().listOfRows();
        assertThat(lines).hasSize(2);
        assertThat(lines).anySatisfy(l -> {
            assertThat(l.get("code")).isEqualTo("MERCHANT_PAYABLE");
            assertThat(l.get("side")).isEqualTo("DEBIT");
        });
        assertThat(lines).anySatisfy(l -> {
            assertThat(l.get("code")).isEqualTo("PROVIDER_RECEIVABLE");
            assertThat(l.get("side")).isEqualTo("CREDIT");
        });

        mvc.perform(get("/v1/ledger/trial-balance").header("X-API-Key", API_KEY))
                .andExpect(jsonPath("$.balanced").value(true));
    }

    @Test
    void partialRefundsAccumulateAndThenRefuseToOverRefund() throws Exception {
        Paid paid = createPaidPayment(100_000);

        refund(paid.paymentId(), "rf-a-" + UUID.randomUUID(), 40_000L)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"));

        mvc.perform(get("/v1/payments/" + paid.paymentId()).header("X-API-Key", API_KEY))
                .andExpect(jsonPath("$.status").value("PARTIALLY_REFUNDED"));

        refund(paid.paymentId(), "rf-b-" + UUID.randomUUID(), 20_000L)
                .andExpect(status().isCreated());

        refund(paid.paymentId(), "rf-c-" + UUID.randomUUID(), 50_000L)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("REFUND_EXCEEDS_CAPTURE"));

        assertThat(jdbc.sql("select coalesce(sum(amount_minor),0) from refund where payment_id = ? " +
                "and status = 'SUCCEEDED'").param(UUID.fromString(paid.paymentId()))
                .query(Long.class).single()).isEqualTo(60_000L);
    }

    @Test
    void replayingTheSameKeyReturnsTheOriginalRefund() throws Exception {
        Paid paid = createPaidPayment(80_000);
        String key = "rf-same-" + UUID.randomUUID();

        MvcResult first = refund(paid.paymentId(), key, 30_000L)
                .andExpect(status().isCreated()).andReturn();
        MvcResult second = refund(paid.paymentId(), key, 30_000L)
                .andExpect(status().isCreated()).andReturn();

        String firstId = com.jayway.jsonpath.JsonPath.read(
                first.getResponse().getContentAsString(), "$.id");
        String secondId = com.jayway.jsonpath.JsonPath.read(
                second.getResponse().getContentAsString(), "$.id");
        assertThat(secondId).isEqualTo(firstId);

        assertThat(jdbc.sql("select count(*) from refund where payment_id = ?")
                .param(UUID.fromString(paid.paymentId())).query(Integer.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("select count(*) from journal_entry where refund_id = ?")
                .param(UUID.fromString(firstId)).query(Integer.class).single()).isEqualTo(1);
    }

    @Test
    void refundingAPendingPaymentIsAConflict() throws Exception {
        MvcResult created = mvc.perform(post("/v1/payments")
                        .header("X-API-Key", API_KEY).header("Idempotency-Key", "rf-pending-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amountMinor\":50000,\"currency\":\"IDR\",\"method\":\"QRIS\"}"))
                .andExpect(status().isCreated()).andReturn();
        String paymentId = com.jayway.jsonpath.JsonPath.read(
                created.getResponse().getContentAsString(), "$.id");

        refund(paymentId, "rf-pending-key-" + UUID.randomUUID(), 10_000L)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_TRANSITION"));
    }

    @Test
    void postSettlementRefundUsesMerchantReceivable() throws Exception {
        Paid paid = createPaidPayment(100_000);
        jdbc.sql("update payment set status = 'SETTLED' where id = ?")
                .param(UUID.fromString(paid.paymentId())).update();

        refund(paid.paymentId(), "rf-late-" + UUID.randomUUID(), 25_000L)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.postSettlement").value(true));

        UUID refundId = jdbc.sql("select id from refund where payment_id = ?")
                .param(UUID.fromString(paid.paymentId())).query(UUID.class).single();
        List<String> codes = jdbc.sql("""
                        select a.code from journal_line l
                        join journal_entry e on e.id = l.entry_id
                        join account a on a.id = l.account_id
                        where e.refund_id = ? order by a.code
                        """).param(refundId).query(String.class).list();
        assertThat(codes).containsExactly("BANK_CASH", "MERCHANT_RECEIVABLE");

        mvc.perform(get("/v1/ledger/trial-balance").header("X-API-Key", API_KEY))
                .andExpect(jsonPath("$.balanced").value(true));
    }
}
