package com.agentai.paymentgateway.settlement;

import com.agentai.paymentgateway.support.PostgresTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
class SettlementImportIT extends PostgresTestBase {

    static final String API_KEY = "sk_demo_merchant_key";
    static final String ADMIN_KEY = "dev-admin-key";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    SettlementService settlements;

    private record Payment(String id, String providerRef, long amountMinor) {
    }

    private Payment create(long amountMinor) throws Exception {
        MvcResult result = mvc.perform(post("/v1/payments")
                        .header("X-API-Key", API_KEY)
                        .header("Idempotency-Key", "st-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amountMinor\":" + amountMinor
                                + ",\"currency\":\"IDR\",\"method\":\"VA_BCA\"}"))
                .andExpect(status().isCreated()).andReturn();
        String body = result.getResponse().getContentAsString();
        return new Payment(
                com.jayway.jsonpath.JsonPath.read(body, "$.id"),
                com.jayway.jsonpath.JsonPath.read(body, "$.providerRef"),
                amountMinor);
    }

    private Payment paid(long amountMinor) throws Exception {
        Payment payment = create(amountMinor);
        String va = jdbc.sql("select va_number from payment where id = ?")
                .param(UUID.fromString(payment.id())).query(String.class).single();
        mvc.perform(post("/v1/simulator/pay/" + va)).andExpect(status().isOk());
        return payment;
    }

    private String csv(String... rows) {
        return "type,provider_ref,amount_minor,fee_minor,settled_at\n" + String.join("\n", rows) + "\n";
    }

    private String row(String type, String ref, long amount, long fee) {
        return type + "," + ref + "," + amount + "," + fee + "," + Instant.now();
    }

    private org.springframework.test.web.servlet.ResultActions importCsv(LocalDate date, String csv)
            throws Exception {
        String body = "{\"provider\":\"simulator\",\"settlementDate\":\"" + date + "\",\"csv\":\""
                + csv.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\"}";
        return mvc.perform(post("/v1/settlements/import")
                .header("X-Admin-Key", ADMIN_KEY)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private String paymentStatus(String paymentId) {
        return jdbc.sql("select status from payment where id = ?")
                .param(UUID.fromString(paymentId)).query(String.class).single();
    }

    @Test
    void importSettlesCapturedPaymentsAndBalancesLedger() throws Exception {
        Payment payment = paid(100_000);
        LocalDate date = LocalDate.of(2025, 1, 1).plusDays(Math.abs(UUID.randomUUID().hashCode()) % 5000);

        importCsv(date, csv(row("CAPTURE", payment.providerRef(), 100_000, 700)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.settled").value(1));

        assertThat(paymentStatus(payment.id())).isEqualTo("SETTLED");
        UUID paymentId = UUID.fromString(payment.id());
        assertThat(jdbc.sql("select count(*) from journal_entry where payment_id = ? " +
                "and entry_type = 'SETTLEMENT'").param(paymentId)
                .query(Integer.class).single()).isEqualTo(1);

        mvc.perform(get("/v1/ledger/trial-balance").header("X-API-Key", API_KEY))
                .andExpect(jsonPath("$.balanced").value(true));
    }

    @Test
    void settlementRecoversAPendingPayment() throws Exception {
        Payment pending = create(150_000);
        LocalDate date = LocalDate.of(2024, 6, 1).plusDays(Math.abs(UUID.randomUUID().hashCode()) % 800);

        importCsv(date, csv(row("CAPTURE", pending.providerRef(), 150_000, 1050)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recovered").value(1));

        assertThat(paymentStatus(pending.id())).isEqualTo("SETTLED");
        assertThat(jdbc.sql("select count(*) from journal_entry where payment_id = ?")
                .param(UUID.fromString(pending.id())).query(Integer.class).single()).isEqualTo(2);
    }

    @Test
    void amountMismatchIsReportedAndDoesNotSettle() throws Exception {
        Payment payment = paid(90_000);
        LocalDate date = LocalDate.of(2023, 3, 1).plusDays(Math.abs(UUID.randomUUID().hashCode()) % 900);

        importCsv(date, csv(row("CAPTURE", payment.providerRef(), 91_000, 637)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.amountMismatch").value(1));

        assertThat(paymentStatus(payment.id())).isEqualTo("PAID");

        mvc.perform(get("/v1/reconciliation/" + date).header("X-API-Key", API_KEY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.missingInSystem").value(0))
                .andExpect(jsonPath("$.amountMismatchRefs[0]").value(payment.providerRef()));
    }

    @Test
    void importingTheSameDateTwiceIsRejected() throws Exception {
        Payment payment = paid(60_000);
        LocalDate date = LocalDate.of(2022, 2, 2).plusDays(Math.abs(UUID.randomUUID().hashCode()) % 700);
        String body = csv(row("CAPTURE", payment.providerRef(), 60_000, 420));

        importCsv(date, body).andExpect(status().isOk());
        importCsv(date, body).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SETTLEMENT_ALREADY_IMPORTED"));
    }

    @Test
    void exportContainsOurCaptureWithFee() throws Exception {
        Payment payment = paid(120_000);
        String csvOut = settlements.exportCsv("simulator", LocalDate.now());

        assertThat(csvOut).startsWith("type,provider_ref,amount_minor,fee_minor,settled_at");
        assertThat(csvOut).contains("CAPTURE," + payment.providerRef() + ",120000,840,");
    }

    @Test
    void missingInSettlementIsReportedForTomorrow() throws Exception {
        Payment payment = paid(40_000);
        LocalDate tomorrow = LocalDate.now().plusDays(1);

        mvc.perform(get("/v1/reconciliation/" + tomorrow).header("X-API-Key", API_KEY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.missingInSettlementRefs", org.hamcrest.Matchers.hasItem(
                        payment.providerRef())));
    }
}
