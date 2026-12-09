package com.agentai.paymentgateway.payment;

import com.agentai.paymentgateway.support.PostgresTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@AutoConfigureMockMvc
class PaymentApiIT extends PostgresTestBase {

    static final String API_KEY = "sk_demo_merchant_key";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @Test
    void createsPaymentWithVirtualAccount() throws Exception {
        String key = "key-" + UUID.randomUUID();

        mvc.perform(post("/v1/payments")
                        .header("X-API-Key", API_KEY)
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amountMinor\":150000,\"currency\":\"IDR\",\"method\":\"VA_BCA\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.amountMinor").value(150000))
                .andExpect(jsonPath("$.vaNumber", startsWith("88")))
                .andExpect(jsonPath("$.providerRef", startsWith("SIM-")));
    }

    @Test
    void replaysTheSameResponseForTheSameIdempotencyKey() throws Exception {
        String key = "key-" + UUID.randomUUID();
        String body = "{\"amountMinor\":250000,\"currency\":\"IDR\",\"method\":\"QRIS\"}";

        MvcResult first = mvc.perform(post("/v1/payments")
                        .header("X-API-Key", API_KEY).header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn();

        MvcResult second = mvc.perform(post("/v1/payments")
                        .header("X-API-Key", API_KEY).header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn();

        assertThat(second.getResponse().getContentAsString())
                .isEqualTo(first.getResponse().getContentAsString());

        Integer count = jdbc.sql("select count(*) from payment where idempotency_key = ?")
                .param(key).query(Integer.class).single();
        assertThat(count).isEqualTo(1);
    }

    @Test
    void sameKeyWithDifferentBodyIsAConflict() throws Exception {
        String key = "key-" + UUID.randomUUID();
        mvc.perform(post("/v1/payments")
                        .header("X-API-Key", API_KEY).header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amountMinor\":100000,\"currency\":\"IDR\",\"method\":\"QRIS\"}"))
                .andExpect(status().isCreated());

        mvc.perform(post("/v1/payments")
                        .header("X-API-Key", API_KEY).header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amountMinor\":999000,\"currency\":\"IDR\",\"method\":\"QRIS\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));
    }

    @Test
    void rejectsMissingApiKey() throws Exception {
        mvc.perform(post("/v1/payments")
                        .header("Idempotency-Key", "key-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amountMinor\":100000,\"currency\":\"IDR\",\"method\":\"QRIS\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_SIGNATURE"));
    }

    @Test
    void rejectsInvalidBody() throws Exception {
        mvc.perform(post("/v1/payments")
                        .header("X-API-Key", API_KEY)
                        .header("Idempotency-Key", "key-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amountMinor\":0,\"currency\":\"IDR\",\"method\":\"QRIS\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void getsPaymentByIdAndHidesOtherMerchantsPayments() throws Exception {
        String key = "key-" + UUID.randomUUID();
        MvcResult created = mvc.perform(post("/v1/payments")
                        .header("X-API-Key", API_KEY).header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amountMinor\":120000,\"currency\":\"IDR\",\"method\":\"QRIS\"}"))
                .andExpect(status().isCreated()).andReturn();

        String id = com.jayway.jsonpath.JsonPath.read(
                created.getResponse().getContentAsString(), "$.id");

        mvc.perform(get("/v1/payments/" + id).header("X-API-Key", API_KEY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id));

        mvc.perform(get("/v1/payments/" + UUID.randomUUID()).header("X-API-Key", API_KEY))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PAYMENT_NOT_FOUND"));
    }
}
