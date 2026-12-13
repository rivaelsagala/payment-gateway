package com.agentai.paymentgateway.webhook.midtrans;

import com.agentai.paymentgateway.shared.error.ApiException;
import com.agentai.paymentgateway.webhook.WebhookEvent;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MidtransWebhookTest {

    static final String SERVER_KEY = "server-key";
    final ObjectMapper mapper = JsonMapper.builder().build();

    private byte[] notification(String orderId, String status, String gross, String fraud,
                                boolean correctSignature) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("order_id", orderId);
        body.put("status_code", "200");
        body.put("gross_amount", gross);
        body.put("transaction_status", status);
        body.put("fraud_status", fraud);
        body.put("transaction_id", "trx-1");
        String expected = MidtransWebhookVerifier.sha512Hex(
                orderId + "200" + gross + SERVER_KEY);
        body.put("signature_key", correctSignature ? expected : "deadbeef");
        return mapper.writeValueAsBytes(body);
    }

    @Test
    void verifiesTheMidtransSignatureFormula() {
        var verifier = new MidtransWebhookVerifier(mapper, SERVER_KEY);
        byte[] valid = notification("order-1", "settlement", "100000.00", "accept", true);
        verifier.verify(valid, Map.of());

        byte[] invalid = notification("order-1", "settlement", "100000.00", "accept", false);
        assertThatThrownBy(() -> verifier.verify(invalid, Map.of()))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("signature");
    }

    @Test
    void settlementMapsToPaidWithOrderIdAsReference() {
        var parser = new MidtransWebhookEventParser(mapper);
        WebhookEvent event = parser.parse(
                notification("order-1", "settlement", "100000.00", "accept", true));

        assertThat(event.type()).isEqualTo("payment.paid");
        assertThat(event.paymentRef()).isEqualTo("order-1");
        assertThat(event.amountMinor()).isEqualTo(100_000);
        assertThat(event.currency()).isEqualTo("IDR");
    }

    @Test
    void challengeOrPendingDoesNotCountAsPaid() {
        var parser = new MidtransWebhookEventParser(mapper);

        assertThat(parser.parse(notification("order-1", "capture", "100000.00", "challenge", true))
                .isPaid()).isFalse();
        assertThat(parser.parse(notification("order-1", "pending", "100000.00", "accept", true))
                .isPaid()).isFalse();
    }
}
