package com.agentai.paymentgateway.webhook;

import com.agentai.paymentgateway.support.PostgresTestBase;
import com.agentai.paymentgateway.shared.Hmac;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
class WebhookApiIT extends PostgresTestBase {

    static final String API_KEY = "sk_demo_merchant_key";
    static final String SECRET = "simulator-dev-secret";
    static final String DEMO_MERCHANT = "00000000-0000-0000-0000-000000000001";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    WebhookProcessor processor;

    private String createPayment(long amountMinor) throws Exception {
        MvcResult result = mvc.perform(post("/v1/payments")
                        .header("X-API-Key", API_KEY).header("Idempotency-Key", "wh-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amountMinor\":" + amountMinor
                                + ",\"currency\":\"IDR\",\"method\":\"VA_BCA\"}"))
                .andExpect(status().isCreated()).andReturn();
        return com.jayway.jsonpath.JsonPath.read(result.getResponse().getContentAsString(), "$.vaNumber");
    }

    private String event(String eventId, String va, long amountMinor) {
        return "{\"id\":\"" + eventId + "\",\"type\":\"payment.paid\",\"paymentRef\":\"" + va
                + "\",\"amountMinor\":" + amountMinor + ",\"currency\":\"IDR\",\"paidAt\":\""
                + Instant.now() + "\"}";
    }

    private String signature(String body) {
        long timestamp = Instant.now().getEpochSecond();
        return "t=" + timestamp + ",v1=" + Hmac.sha256Hex(SECRET, timestamp + "." + body);
    }

    private org.springframework.test.web.servlet.ResultActions deliver(String body, String signature)
            throws Exception {
        return mvc.perform(post("/v1/webhooks/simulator")
                .header("X-Signature", signature)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    @Test
    void signedPaidWebhookMarksPaymentPaidAndPostsOneJournal() throws Exception {
        String va = createPayment(100_000);
        String body = event("evt-" + UUID.randomUUID(), va, 100_000);

        deliver(body, signature(body)).andExpect(status().isOk());

        assertThat(jdbc.sql("select status from payment where va_number = ?").param(va)
                .query(String.class).single()).isEqualTo("PAID");
        assertThat(jdbc.sql("select count(*) from journal_entry e join payment p on p.id = e.payment_id " +
                "where p.va_number = ?").param(va).query(Integer.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("select status from webhook_inbox where provider = 'simulator'")
                .query(String.class).list()).contains("PROCESSED");
    }

    @Test
    void duplicateEventIsANoOp() throws Exception {
        String va = createPayment(120_000);
        String body = event("evt-dup-" + UUID.randomUUID(), va, 120_000);
        String signature = signature(body);

        deliver(body, signature).andExpect(status().isOk());
        deliver(body, signature).andExpect(status().isOk());

        Integer journals = jdbc.sql("select count(*) from journal_entry e join payment p on p.id = e.payment_id " +
                "where p.va_number = ?").param(va).query(Integer.class).single();
        assertThat(journals).isEqualTo(1);
    }

    @Test
    void rejectsBadAndStaleSignatures() throws Exception {
        String va = createPayment(130_000);
        String body = event("evt-bad-" + UUID.randomUUID(), va, 130_000);

        deliver(body, "t=" + Instant.now().getEpochSecond() + ",v1=deadbeef")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_SIGNATURE"));

        long stale = Instant.now().minusSeconds(3600).getEpochSecond();
        deliver(body, "t=" + stale + ",v1=" + Hmac.sha256Hex(SECRET, stale + "." + body))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void unknownReferenceIsParkedThenReprocessed() throws Exception {
        String va = "88" + String.format("%012d", Math.abs(UUID.randomUUID().hashCode()) % 1_000_000_000_000L);
        String eventId = "evt-late-" + UUID.randomUUID();
        String body = event(eventId, va, 90_000);

        deliver(body, signature(body)).andExpect(status().isOk());

        assertThat(jdbc.sql("select status from webhook_inbox where provider_event_id = ?")
                .param(eventId).query(String.class).single()).isEqualTo("PARKED");

        // The payment row shows up late; the parked event must settle it.
        jdbc.sql("insert into payment (id, merchant_id, idempotency_key, request_hash, amount_minor, " +
                        "currency, method, status, provider, provider_ref, va_number, expires_at) " +
                        "values (?, ?, ?, 'hash', 90000, 'IDR', 'VA_BCA', 'PENDING', 'simulator', 'SIM-LATE', ?, ?)")
                .params(UUID.randomUUID(), UUID.fromString(DEMO_MERCHANT), "late-" + eventId, va,
                        OffsetDateTime.now(ZoneOffset.UTC).plusMinutes(10))
                .update();
        jdbc.sql("update webhook_inbox set next_attempt_at = now() - interval '1 second' " +
                "where provider_event_id = ?").param(eventId).update();

        processor.retryDue(10);

        assertThat(jdbc.sql("select status from payment where va_number = ?").param(va)
                .query(String.class).single()).isEqualTo("PAID");
        assertThat(jdbc.sql("select status from webhook_inbox where provider_event_id = ?")
                .param(eventId).query(String.class).single()).isEqualTo("PROCESSED");
    }
}
