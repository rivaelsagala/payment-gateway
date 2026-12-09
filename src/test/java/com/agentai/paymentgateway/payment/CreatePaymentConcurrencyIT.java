package com.agentai.paymentgateway.payment;

import com.agentai.paymentgateway.support.PostgresTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

@AutoConfigureMockMvc
class CreatePaymentConcurrencyIT extends PostgresTestBase {

    static final String API_KEY = "sk_demo_merchant_key";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @Test
    void tenParallelRequestsWithOneKeyCreateExactlyOnePayment() throws Exception {
        String key = "race-" + UUID.randomUUID();
        ExecutorService pool = Executors.newFixedThreadPool(10);
        List<Callable<Integer>> tasks = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            tasks.add(() -> mvc.perform(post("/v1/payments")
                            .header("X-API-Key", API_KEY).header("Idempotency-Key", key)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"amountMinor\":777000,\"currency\":\"IDR\",\"method\":\"QRIS\"}"))
                    .andReturn().getResponse().getStatus());
        }

        List<Future<Integer>> results = pool.invokeAll(tasks);
        pool.shutdown();

        List<Integer> statuses = new ArrayList<>();
        for (Future<Integer> result : results) {
            statuses.add(result.get());
        }

        Integer payments = jdbc.sql("select count(*) from payment where idempotency_key = ?")
                .param(key).query(Integer.class).single();
        assertThat(payments).isEqualTo(1);
        assertThat(statuses).allMatch(s -> s == 201 || s == 409);
        assertThat(statuses).contains(201);
    }
}
