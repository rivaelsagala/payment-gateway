package com.agentai.paymentgateway.provider.midtrans;

import com.agentai.paymentgateway.payment.domain.PaymentMethod;
import com.agentai.paymentgateway.provider.ChargeCommand;
import com.agentai.paymentgateway.provider.ChargeResult;
import com.agentai.paymentgateway.provider.ProviderDeclinedException;
import com.agentai.paymentgateway.provider.RefundCommand;
import com.agentai.paymentgateway.provider.RefundResult;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Contract tests against a local HTTP stub, so no Midtrans account is needed. */
class MidtransProviderTest {

    ObjectMapper mapper = JsonMapper.builder().build();
    HttpServer server;
    MidtransPaymentProvider provider;
    final AtomicReference<String> lastChargeBody = new AtomicReference<>();

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(0), 0);

        server.createContext("/v2/charge", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            lastChargeBody.set(body);
            if (body.contains("\"order_id\":\"declined\"")) {
                respond(exchange, 402, "{\"status_code\":\"402\",\"status_message\":\"denied\"}");
                return;
            }
            if (body.contains("\"payment_type\":\"qris\"")) {
                respond(exchange, 200, "{\"status_code\":\"201\",\"transaction_id\":\"trx-q\",\"actions\":[]}");
                return;
            }
            respond(exchange, 200, "{\"status_code\":\"201\",\"transaction_id\":\"trx-1\","
                    + "\"va_numbers\":[{\"bank\":\"bca\",\"va_number\":\"1234567890\"}]}");
        });

        server.createContext("/v2/order-1/refund", exchange ->
                respond(exchange, 200, "{\"status_code\":\"200\",\"refund_key\":\"r-1\"}"));

        server.createContext("/v2/order-1/status", exchange ->
                respond(exchange, 200, "{\"status_code\":\"200\",\"transaction_status\":\"settlement\"}"));

        server.start();
        provider = new MidtransPaymentProvider(
                "http://localhost:" + server.getAddress().getPort(), "server-key", mapper);
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private void respond(com.sun.net.httpserver.HttpExchange exchange, int status, String body)
            throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    @Test
    void chargeBankTransferReturnsTheVirtualAccount() {
        ChargeResult result = provider.charge(new ChargeCommand("order-1",
                com.agentai.paymentgateway.shared.money.Money.of(100_000, "IDR"),
                PaymentMethod.VA_BCA));

        assertThat(result.providerRef()).isEqualTo("order-1");
        assertThat(result.vaNumber()).isEqualTo("1234567890");
        assertThat(lastChargeBody.get()).contains("\"payment_type\":\"bank_transfer\"")
                .contains("\"bank\":\"bca\"")
                .contains("\"gross_amount\":\"100000.00\"");
    }

    @Test
    void qrisChargeHasNoVirtualAccount() {
        ChargeResult result = provider.charge(new ChargeCommand("order-q",
                com.agentai.paymentgateway.shared.money.Money.of(50_000, "IDR"),
                PaymentMethod.QRIS));

        assertThat(result.vaNumber()).isNull();
    }

    @Test
    void declinedChargeBecomesProviderDeclined() {
        assertThatThrownBy(() -> provider.charge(new ChargeCommand("declined",
                com.agentai.paymentgateway.shared.money.Money.of(10_000, "IDR"),
                PaymentMethod.VA_BCA)))
                .isInstanceOf(ProviderDeclinedException.class);
    }

    @Test
    void refundAndStatusAreMapped() {
        RefundResult refund = provider.refund(new RefundCommand("order-1", "r-1",
                com.agentai.paymentgateway.shared.money.Money.of(25_000, "IDR")));
        assertThat(refund.accepted()).isTrue();

        var status = provider.fetchStatus("order-1");
        assertThat(status).isPresent();
        assertThat(status.get().paid()).isTrue();
    }
}
