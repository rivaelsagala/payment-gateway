package com.agentai.paymentgateway.notify;

import com.agentai.paymentgateway.merchant.WebhookSecretCipher;
import com.agentai.paymentgateway.shared.Hmac;
import com.agentai.paymentgateway.support.PostgresTestBase;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
class OutboxDeliveryIT extends PostgresTestBase {

    static final String API_KEY = "sk_demo_merchant_key";
    static final String SIM_SECRET = "simulator-dev-secret";
    static final String DEMO_MERCHANT = "00000000-0000-0000-0000-000000000001";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    OutboxDispatcher dispatcher;

    @Autowired
    WebhookSecretCipher cipher;

    HttpServer server;
    final AtomicReference<String> receivedBody = new AtomicReference<>();
    final AtomicReference<String> receivedSignature = new AtomicReference<>();
    final AtomicReference<String> receivedEventType = new AtomicReference<>();

    private String merchantSecret = "merchant-whsec-test";

    @BeforeEach
    void startReceiver() throws IOException {
        receivedBody.set(null);
        receivedSignature.set(null);
        receivedEventType.set(null);
        server = HttpServer.create(new InetSocketAddress(0), 0);
        server.createContext("/hook", exchange -> {
            receivedBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            receivedSignature.set(exchange.getRequestHeaders().getFirst("X-Signature"));
            receivedEventType.set(exchange.getRequestHeaders().getFirst("X-Event-Type"));
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        server.start();

        jdbc.sql("update merchant set webhook_url = ?, webhook_secret_enc = ? where id = ?")
                .params("http://localhost:" + server.getAddress().getPort() + "/hook",
                        cipher.encrypt(merchantSecret), UUID.fromString(DEMO_MERCHANT))
                .update();
    }

    @AfterEach
    void stopReceiver() {
        server.stop(0);
        jdbc.sql("update merchant set webhook_url = null, webhook_secret_enc = null where id = ?")
                .param(UUID.fromString(DEMO_MERCHANT)).update();
    }

    @Test
    void paidPaymentIsDeliveredOnceWithAValidSignature() throws Exception {
        String va = createPayment();
        String body = "{\"id\":\"evt-" + UUID.randomUUID() + "\",\"type\":\"payment.paid\"," +
                "\"paymentRef\":\"" + va + "\",\"amountMinor\":210000,\"currency\":\"IDR\"," +
                "\"paidAt\":\"" + Instant.now() + "\"}";
        long timestamp = Instant.now().getEpochSecond();
        mvc.perform(post("/v1/webhooks/simulator")
                        .header("X-Signature", "t=" + timestamp + ",v1=" + Hmac.sha256Hex(SIM_SECRET, timestamp + "." + body))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());

        int delivered = dispatcher.dispatchOnce();

        assertThat(delivered).isEqualTo(1);
        assertThat(receivedEventType.get()).isEqualTo("payment.paid");
        assertThat(receivedBody.get()).contains("payment.paid").contains("210000");

        Hmac.SignatureHeader header = Hmac.parseSignatureHeader(receivedSignature.get());
        assertThat(header).isNotNull();
        assertThat(Hmac.sha256Hex(merchantSecret, header.timestampSeconds() + "." + receivedBody.get()))
                .isEqualTo(header.signatureHex());

        // Nothing left to send: a second poll delivers nothing.
        assertThat(dispatcher.dispatchOnce()).isZero();
    }

    private String createPayment() throws Exception {
        MvcResult result = mvc.perform(post("/v1/payments")
                        .header("X-API-Key", API_KEY).header("Idempotency-Key", "ob-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amountMinor\":210000,\"currency\":\"IDR\",\"method\":\"VA_BCA\"}"))
                .andExpect(status().isCreated()).andReturn();
        return com.jayway.jsonpath.JsonPath.read(result.getResponse().getContentAsString(), "$.vaNumber");
    }
}
