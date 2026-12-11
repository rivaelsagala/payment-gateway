package com.agentai.paymentgateway.merchant.adapter.persistence;

import com.agentai.paymentgateway.shared.Hashing;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

/**
 * Resolves an API key to a merchant. Only the hash is stored; keys themselves never touch the
 * database. The pepper is a server-side secret, so a stolen database alone cannot verify keys.
 */
@Component
public class JdbcMerchantDirectory {

    private final JdbcClient jdbc;
    private final String pepper;

    public JdbcMerchantDirectory(JdbcClient jdbc,
                                 @Value("${security.api-key-pepper:dev-pepper}") String pepper) {
        this.jdbc = jdbc;
        this.pepper = pepper;
    }

    public record Merchant(UUID id, String name) {
    }

    public record WebhookConfig(String url, String secretEnc) {
    }

    public Optional<WebhookConfig> webhookConfig(UUID merchantId) {
        return jdbc.sql("select webhook_url, webhook_secret_enc from merchant where id = ?")
                .param(merchantId)
                .query((rs, rowNum) -> new WebhookConfig(rs.getString("webhook_url"),
                        rs.getString("webhook_secret_enc")))
                .optional();
    }

    public Optional<Merchant> authenticate(String rawApiKey) {
        if (rawApiKey == null || rawApiKey.isBlank()) {
            return Optional.empty();
        }
        String hash = hash(rawApiKey);
        return jdbc.sql("select id, name from merchant where api_key_hash = ? and status = 'ACTIVE'")
                .param(hash)
                .query((rs, rowNum) -> new Merchant(
                        (UUID) rs.getObject("id"), rs.getString("name")))
                .optional();
    }

    public String hash(String rawApiKey) {
        return Hashing.sha256Hex(pepper + "|" + rawApiKey);
    }
}
