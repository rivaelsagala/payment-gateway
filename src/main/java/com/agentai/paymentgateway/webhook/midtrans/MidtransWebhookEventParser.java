package com.agentai.paymentgateway.webhook.midtrans;

import com.agentai.paymentgateway.shared.error.ApiErrorCode;
import com.agentai.paymentgateway.shared.error.ApiException;
import com.agentai.paymentgateway.webhook.WebhookEvent;
import com.agentai.paymentgateway.webhook.WebhookEventParser;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Maps a Midtrans notification to our event. Only settlement/capture with accepted fraud status
 * counts as paid; everything else is ignored by the processor.
 */
@Component
public class MidtransWebhookEventParser implements WebhookEventParser {

    private final ObjectMapper objectMapper;

    public MidtransWebhookEventParser(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public String provider() {
        return "midtrans";
    }

    @Override
    public WebhookEvent parse(byte[] rawBody) {
        try {
            JsonNode node = objectMapper.readTree(rawBody);
            String transactionStatus = text(node, "transaction_status");
            String fraudStatus = text(node, "fraud_status");
            boolean paid = ("settlement".equals(transactionStatus) || "capture".equals(transactionStatus))
                    && (fraudStatus == null || "accept".equals(fraudStatus));

            BigDecimal gross = new BigDecimal(text(node, "gross_amount"));
            long amountMinor = gross.stripTrailingZeros().longValueExact();

            return new WebhookEvent(
                    text(node, "transaction_id"),
                    paid ? "payment.paid" : "payment." + transactionStatus,
                    text(node, "order_id"),
                    amountMinor,
                    "IDR",
                    Instant.now());
        } catch (RuntimeException e) {
            throw new ApiException(ApiErrorCode.VALIDATION_FAILED, "invalid midtrans notification");
        }
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asString();
    }
}
