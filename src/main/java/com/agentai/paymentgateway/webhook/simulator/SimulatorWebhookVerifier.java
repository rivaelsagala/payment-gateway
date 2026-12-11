package com.agentai.paymentgateway.webhook.simulator;

import com.agentai.paymentgateway.shared.Hmac;
import com.agentai.paymentgateway.shared.error.ApiErrorCode;
import com.agentai.paymentgateway.shared.error.ApiException;
import com.agentai.paymentgateway.webhook.WebhookVerifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;

/**
 * Simulator signatures: {@code X-Signature: t=<epoch>,v1=<hex hmac of "t.body">}.
 * The timestamp window blocks replay of old captures.
 */
@Component
public class SimulatorWebhookVerifier implements WebhookVerifier {

    public static final String SIGNATURE_HEADER = "X-Signature";

    private final String secret;
    private final Duration tolerance;

    public SimulatorWebhookVerifier(
            @Value("${app.simulator.webhook-secret:simulator-dev-secret}") String secret,
            @Value("${app.webhook.tolerance:PT5M}") Duration tolerance) {
        this.secret = secret;
        this.tolerance = tolerance;
    }

    @Override
    public String provider() {
        return "simulator";
    }

    @Override
    public void verify(byte[] rawBody, Map<String, String> headers) {
        Hmac.SignatureHeader header = Hmac.parseSignatureHeader(headers.get(SIGNATURE_HEADER));
        if (header == null) {
            throw new ApiException(ApiErrorCode.INVALID_SIGNATURE, "missing or malformed signature");
        }
        long ageSeconds = Math.abs(Instant.now().getEpochSecond() - header.timestampSeconds());
        if (ageSeconds > tolerance.toSeconds()) {
            throw new ApiException(ApiErrorCode.INVALID_SIGNATURE, "signature timestamp outside tolerance");
        }
        String expected = Hmac.sha256Hex(secret,
                header.timestampSeconds() + "." + new String(rawBody, StandardCharsets.UTF_8));
        if (!Hmac.matches(expected, header.signatureHex())) {
            throw new ApiException(ApiErrorCode.INVALID_SIGNATURE, "signature does not match");
        }
    }
}
