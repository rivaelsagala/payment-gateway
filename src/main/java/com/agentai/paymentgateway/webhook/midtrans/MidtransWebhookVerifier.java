package com.agentai.paymentgateway.webhook.midtrans;

import com.agentai.paymentgateway.shared.error.ApiErrorCode;
import com.agentai.paymentgateway.shared.error.ApiException;
import com.agentai.paymentgateway.webhook.WebhookVerifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;

/**
 * Midtrans signs with SHA-512 over {@code order_id + status_code + gross_amount + serverKey}.
 * The fields come from the JSON body, so the signature is checked against exactly those values.
 */
@Component
public class MidtransWebhookVerifier implements WebhookVerifier {

    private final ObjectMapper objectMapper;
    private final String serverKey;

    public MidtransWebhookVerifier(ObjectMapper objectMapper,
                                   @Value("${app.midtrans.server-key:}") String serverKey) {
        this.objectMapper = objectMapper;
        this.serverKey = serverKey;
    }

    @Override
    public String provider() {
        return "midtrans";
    }

    @Override
    public void verify(byte[] rawBody, Map<String, String> headers) {
        if (serverKey == null || serverKey.isBlank()) {
            throw new ApiException(ApiErrorCode.INVALID_SIGNATURE,
                    "midtrans server key is not configured");
        }
        try {
            JsonNode node = objectMapper.readTree(rawBody);
            String payload = node.get("order_id").asString()
                    + node.get("status_code").asString()
                    + node.get("gross_amount").asString()
                    + serverKey;
            String expected = sha512Hex(payload);
            String provided = node.has("signature_key") ? node.get("signature_key").asString() : null;
            if (provided == null || !MessageDigest.isEqual(
                    expected.getBytes(StandardCharsets.UTF_8),
                    provided.getBytes(StandardCharsets.UTF_8))) {
                throw new ApiException(ApiErrorCode.INVALID_SIGNATURE, "signature does not match");
            }
        } catch (ApiException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new ApiException(ApiErrorCode.INVALID_SIGNATURE, "malformed midtrans notification");
        }
    }

    static String sha512Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-512");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("SHA-512 unavailable", e);
        }
    }
}
