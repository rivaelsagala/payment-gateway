package com.agentai.paymentgateway.provider.midtrans;

import com.agentai.paymentgateway.payment.domain.PaymentMethod;
import com.agentai.paymentgateway.provider.ChargeCommand;
import com.agentai.paymentgateway.provider.ChargeResult;
import com.agentai.paymentgateway.provider.PaymentProvider;
import com.agentai.paymentgateway.provider.ProviderDeclinedException;
import com.agentai.paymentgateway.provider.ProviderStatus;
import com.agentai.paymentgateway.provider.RefundCommand;
import com.agentai.paymentgateway.provider.RefundResult;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Midtrans Core API adapter. Enabled with {@code app.provider=midtrans}; the simulator stays the
 * default so the demo never needs credentials. {@code order_id} is our payment id, which makes a
 * timed-out charge recoverable through {@link #fetchStatus(String)}.
 */
@Component
@ConditionalOnProperty(name = "app.provider", havingValue = "midtrans")
public class MidtransPaymentProvider implements PaymentProvider {

    public static final String CODE = "midtrans";

    private final RestClient http;
    private final ObjectMapper objectMapper;

    public MidtransPaymentProvider(
            @Value("${app.midtrans.base-url:https://api.sandbox.midtrans.com}") String baseUrl,
            @Value("${app.midtrans.server-key:}") String serverKey,
            ObjectMapper objectMapper) {
        if (serverKey == null || serverKey.isBlank()) {
            throw new IllegalStateException("app.midtrans.server-key must be set when provider=midtrans");
        }
        String credentials = Base64.getEncoder()
                .encodeToString((serverKey + ":").getBytes(StandardCharsets.UTF_8));
        this.http = RestClient.builder()
                .baseUrl(baseUrl)
                .defaultHeader("Authorization", "Basic " + credentials)
                .defaultHeader("Accept", MediaType.APPLICATION_JSON_VALUE)
                .build();
        this.objectMapper = objectMapper;
    }

    @Override
    public String code() {
        return CODE;
    }

    @Override
    public ChargeResult charge(ChargeCommand command) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("transaction_details", Map.of(
                "order_id", command.orderId(),
                "gross_amount", amount(command.amount().amountMinor())));
        if (command.method() == PaymentMethod.QRIS) {
            body.put("payment_type", "qris");
            body.put("qris", Map.of("acquirer", "gopay"));
        } else {
            body.put("payment_type", "bank_transfer");
            body.put("bank_transfer", Map.of("bank", bankCode(command.method())));
        }

        try {
            String response = http.post()
                    .uri("/v2/charge")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(String.class);
            JsonNode node = objectMapper.readTree(response);
            String vaNumber = node.has("va_numbers") && node.get("va_numbers").size() > 0
                    ? node.get("va_numbers").get(0).get("va_number").asString()
                    : null;
            return new ChargeResult(command.orderId(), vaNumber, Instant.now().plusSeconds(15 * 60));
        } catch (RestClientResponseException e) {
            throw new ProviderDeclinedException("midtrans declined the charge: " + e.getStatusCode());
        }
    }

    @Override
    public RefundResult refund(RefundCommand command) {
        try {
            String response = http.post()
                    .uri("/v2/{orderId}/refund", command.paymentRef())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("refund_key", command.refundId(),
                            "amount", command.amount().amountMinor()))
                    .retrieve()
                    .body(String.class);
            JsonNode node = objectMapper.readTree(response);
            String statusCode = node.has("status_code") ? node.get("status_code").asString() : "200";
            boolean accepted = statusCode.startsWith("2");
            return new RefundResult(command.refundId(), accepted);
        } catch (RestClientResponseException e) {
            return new RefundResult(null, false);
        }
    }

    @Override
    public Optional<ProviderStatus> fetchStatus(String providerRef) {
        try {
            String response = http.get()
                    .uri("/v2/{orderId}/status", providerRef)
                    .retrieve()
                    .body(String.class);
            JsonNode node = objectMapper.readTree(response);
            String status = node.has("transaction_status")
                    ? node.get("transaction_status").asString() : "";
            boolean paid = "settlement".equals(status) || "capture".equals(status);
            return Optional.of(new ProviderStatus(providerRef, paid,
                    paid ? Instant.now() : null));
        } catch (RestClientResponseException e) {
            return Optional.empty();
        }
    }

    private static String bankCode(PaymentMethod method) {
        return switch (method) {
            case VA_BCA -> "bca";
            case VA_BNI -> "bni";
            case VA_BRI -> "bri";
            case VA_MANDIRI -> "mandiri";
            case QRIS, EWALLET -> "bca";
        };
    }

    private static String amount(long amountMinor) {
        return amountMinor + ".00";
    }
}
