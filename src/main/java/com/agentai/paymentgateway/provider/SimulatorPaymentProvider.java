package com.agentai.paymentgateway.provider;

import com.agentai.paymentgateway.shared.money.MoneyCurrency;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;

/**
 * Deterministic local provider. It never calls the network, so the whole flow is demoable and
 * testable without credentials. Charges whose amount ends in {@code 99} fail on purpose, which
 * gives tests a stable failure path.
 */
@Component
@ConditionalOnProperty(name = "app.provider", havingValue = "simulator", matchIfMissing = true)
public class SimulatorPaymentProvider implements PaymentProvider {

    public static final String CODE = "simulator";
    private static final Duration DEFAULT_EXPIRY = Duration.ofMinutes(15);

    @Override
    public String code() {
        return CODE;
    }

    @Override
    public ChargeResult charge(ChargeCommand command) {
        if (command.amount().amountMinor() % 100 == 99) {
            throw new ProviderDeclinedException("simulator declined the charge by rule (amount ends in 99)");
        }
        String ref = "SIM-" + shortHash(command.orderId());
        String va = vaNumber(command.orderId(), command.amount().currency());
        Instant expiresAt = Instant.now().plus(DEFAULT_EXPIRY);
        return new ChargeResult(ref, va, expiresAt);
    }

    @Override
    public RefundResult refund(RefundCommand command) {
        return new RefundResult("REF-" + shortHash(command.refundId()), true);
    }

    @Override
    public Optional<ProviderStatus> fetchStatus(String providerRef) {
        return Optional.empty();
    }

    public static String vaNumber(String orderId, MoneyCurrency currency) {
        String digits = String.format("%012d",
                Math.abs((long) orderId.hashCode() * 31L + currency.ordinal()) % 1_000_000_000_000L);
        return "88" + digits;
    }

    private static String shortHash(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash).substring(0, 10).toUpperCase();
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
