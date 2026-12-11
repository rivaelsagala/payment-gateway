package com.agentai.paymentgateway.notify;

import com.agentai.paymentgateway.merchant.WebhookSecretCipher;
import com.agentai.paymentgateway.merchant.adapter.persistence.JdbcMerchantDirectory;
import com.agentai.paymentgateway.payment.domain.PaymentRepository;
import com.agentai.paymentgateway.shared.Hmac;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.util.UUID;

/**
 * Delivers a signed merchant webhook. The signature covers {@code timestamp.body} so the receiver
 * can reject stale or tampered deliveries.
 */
@Component
public class MerchantWebhookSender {

    private final RestClient http = RestClient.create();
    private final PaymentRepository payments;
    private final JdbcMerchantDirectory merchants;
    private final WebhookSecretCipher cipher;

    public MerchantWebhookSender(PaymentRepository payments, JdbcMerchantDirectory merchants,
                                 WebhookSecretCipher cipher) {
        this.payments = payments;
        this.merchants = merchants;
        this.cipher = cipher;
    }

    /** Returns true when a delivery happened, false when the merchant has no callback URL. */
    public boolean send(OutboxStore.Event event) {
        UUID merchantId = payments.findById(event.aggregateId())
                .map(p -> p.merchantId())
                .orElseThrow(() -> new IllegalStateException("unknown aggregate " + event.aggregateId()));
        var config = merchants.webhookConfig(merchantId)
                .orElseThrow(() -> new IllegalStateException("unknown merchant " + merchantId));
        if (config.url() == null || config.url().isBlank()) {
            return false;
        }
        long timestamp = Instant.now().getEpochSecond();
        String signature = Hmac.sha256Hex(cipher.decrypt(config.secretEnc()), timestamp + "." + event.payload());

        http.post()
                .uri(config.url())
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Event-Id", event.id().toString())
                .header("X-Event-Type", event.type())
                .header("X-Signature", "t=" + timestamp + ",v1=" + signature)
                .body(event.payload())
                .retrieve()
                .toBodilessEntity();
        return true;
    }
}
