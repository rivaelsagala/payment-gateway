package com.agentai.paymentgateway.payment.application;

import com.agentai.paymentgateway.payment.domain.Payment;
import com.agentai.paymentgateway.payment.domain.PaymentMethod;
import com.agentai.paymentgateway.payment.domain.PaymentRepository;
import com.agentai.paymentgateway.provider.ChargeCommand;
import com.agentai.paymentgateway.provider.ChargeResult;
import com.agentai.paymentgateway.provider.PaymentProvider;
import com.agentai.paymentgateway.provider.ProviderDeclinedException;
import com.agentai.paymentgateway.shared.Hashing;
import com.agentai.paymentgateway.shared.error.ApiErrorCode;
import com.agentai.paymentgateway.shared.error.ApiException;
import com.agentai.paymentgateway.shared.money.Money;
import com.agentai.paymentgateway.shared.money.MoneyCurrency;
import tools.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Service
public class CreatePaymentService {

    private static final Duration EXPIRY = Duration.ofMinutes(15);

    private final PaymentRepository payments;
    private final PaymentProvider provider;
    private final IdempotencyStore idempotency;
    private final ObjectMapper objectMapper;

    public CreatePaymentService(PaymentRepository payments, PaymentProvider provider,
                                IdempotencyStore idempotency, ObjectMapper objectMapper) {
        this.payments = payments;
        this.provider = provider;
        this.idempotency = idempotency;
        this.objectMapper = objectMapper;
    }

    public record Command(long amountMinor, String currency, PaymentMethod method) {

        String hash() {
            return Hashing.sha256Hex(amountMinor + "|" + currency + "|" + method);
        }

        Money money() {
            return Money.of(amountMinor, MoneyCurrency.fromCode(currency));
        }
    }

    @Transactional
    public PaymentView create(UUID merchantId, String idempotencyKey, Command command) {
        String requestHash = command.hash();
        Optional<IdempotencyStore.Record> existing = idempotency.find(merchantId, idempotencyKey);
        if (existing.isPresent()) {
            return replayOrConflict(existing.get(), requestHash);
        }
        if (!idempotency.tryReserve(merchantId, idempotencyKey, requestHash)) {
            IdempotencyStore.Record raced = idempotency.find(merchantId, idempotencyKey)
                    .orElseThrow(() -> new ApiException(ApiErrorCode.IDEMPOTENCY_CONFLICT,
                            "idempotency key is being processed"));
            return replayOrConflict(raced, requestHash);
        }

        Instant now = Instant.now();
        Payment payment = Payment.create(merchantId, idempotencyKey, requestHash, command.money(),
                command.method(), provider.code(), now.plus(EXPIRY), now);
        payment = payments.save(payment);

        try {
            ChargeResult result = provider.charge(new ChargeCommand(
                    payment.id().toString(), command.money(), command.method()));
            payment.markPending(result.providerRef(), result.vaNumber(), now);
            payment = payments.save(payment);
        } catch (ProviderDeclinedException declined) {
            payment.markFailed(now);
            payment = payments.save(payment);
        }

        PaymentView view = PaymentView.from(payment);
        idempotency.complete(merchantId, idempotencyKey, 201, toJson(view), payment.id());
        return view;
    }

    private PaymentView replayOrConflict(IdempotencyStore.Record record, String requestHash) {
        if (!record.requestHash().equals(requestHash)) {
            throw new ApiException(ApiErrorCode.IDEMPOTENCY_CONFLICT,
                    "idempotency key was already used with a different request");
        }
        if (!record.hasResponse()) {
            throw new ApiException(ApiErrorCode.IDEMPOTENCY_CONFLICT,
                    "idempotency key is being processed");
        }
        return objectMapper.readValue(record.responseBody(), PaymentView.class);
    }

    private String toJson(PaymentView view) {
        return objectMapper.writeValueAsString(view);
    }
}
