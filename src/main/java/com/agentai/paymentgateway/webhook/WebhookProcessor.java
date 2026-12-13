package com.agentai.paymentgateway.webhook;

import com.agentai.paymentgateway.payment.application.MarkPaymentPaidService;
import com.agentai.paymentgateway.payment.application.PaymentView;
import com.agentai.paymentgateway.payment.domain.Payment;
import com.agentai.paymentgateway.payment.domain.PaymentRepository;
import com.agentai.paymentgateway.shared.error.ApiErrorCode;
import com.agentai.paymentgateway.shared.error.ApiException;
import tools.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Verify → persist to inbox → process. Processing is idempotent, so a retry cannot double-post.
 * Unknown payments are parked instead of failing the provider request: the payment may simply
 * have been created a moment later.
 */
@Service
public class WebhookProcessor {

    public static final int MAX_ATTEMPTS = 5;
    private static final Logger log = LoggerFactory.getLogger(WebhookProcessor.class);

    private final Map<String, WebhookVerifier> verifiers;
    private final Map<String, WebhookEventParser> parsers;
    private final WebhookInboxStore inbox;
    private final PaymentRepository payments;
    private final MarkPaymentPaidService markPaid;
    private final ObjectMapper objectMapper;

    public WebhookProcessor(List<WebhookVerifier> verifiers, List<WebhookEventParser> parsers,
                            WebhookInboxStore inbox,
                            PaymentRepository payments, MarkPaymentPaidService markPaid,
                            ObjectMapper objectMapper) {
        this.verifiers = verifiers.stream()
                .collect(java.util.stream.Collectors.toMap(WebhookVerifier::provider, v -> v));
        this.parsers = parsers.stream()
                .collect(java.util.stream.Collectors.toMap(WebhookEventParser::provider, p -> p));
        this.inbox = inbox;
        this.payments = payments;
        this.markPaid = markPaid;
        this.objectMapper = objectMapper;
    }

    public void handle(String provider, byte[] rawBody, Map<String, String> headers) {
        WebhookVerifier verifier = verifiers.get(provider);
        if (verifier == null) {
            throw new ApiException(ApiErrorCode.NOT_FOUND, "unknown provider " + provider);
        }
        verifier.verify(rawBody, headers);

        WebhookEvent event = parse(provider, rawBody);
        var inboxId = inbox.insertIfNew(provider, event.id(), new String(rawBody));
        if (inboxId.isEmpty()) {
            log.info("duplicate webhook provider={} event={}", provider, event.id());
            return;
        }
        process(inboxId.get(), event, provider);
    }

    private WebhookEvent parse(String provider, byte[] rawBody) {
        WebhookEventParser parser = parsers.get(provider);
        if (parser == null) {
            throw new ApiException(ApiErrorCode.NOT_FOUND, "no event parser for " + provider);
        }
        return parser.parse(rawBody);
    }

    /** No surrounding transaction: each store call and the payment transition commit on their own. */
    void process(long inboxId, WebhookEvent event, String provider) {
        try {
            if (!event.isPaid()) {
                inbox.markProcessed(inboxId);
                return;
            }
            Payment payment = payments.findByVaNumber(event.paymentRef())
                    .or(() -> payments.findByProviderRef(provider, event.paymentRef()))
                    .orElseThrow(() -> new ApiException(ApiErrorCode.PAYMENT_NOT_FOUND,
                            "no payment for reference " + event.paymentRef()));
            if (payment.amount().amountMinor() != event.amountMinor()
                    || !payment.amount().currency().name().equals(event.currency())) {
                throw new ApiException(ApiErrorCode.VALIDATION_FAILED,
                        "webhook amount does not match the payment");
            }
            PaymentView ignored = "midtrans".equals(provider)
                    ? markPaid.markPaidByProviderRef(provider, event.paymentRef())
                    : markPaid.markPaidByVa(event.paymentRef());
            inbox.markProcessed(inboxId);
        } catch (ApiException e) {
            park(inboxId, e.getMessage());
        } catch (Exception e) {
            log.warn("webhook processing failed inboxId={}", inboxId, e);
            park(inboxId, e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    private void park(long inboxId, String error) {
        int attempts = inbox.attempts(inboxId);
        if (attempts + 1 >= MAX_ATTEMPTS) {
            inbox.markFailed(inboxId, error);
            return;
        }
        long backoffSeconds = Math.min(300, 15L * (1L << attempts));
        inbox.markParked(inboxId, error, Instant.now().plusSeconds(backoffSeconds));
    }

    /** Called by the scheduled job. Returns how many rows were retried. */
    public int retryDue(int limit) {
        List<WebhookInboxStore.ParkedEvent> due = inbox.dueForRetry(limit);
        int retried = 0;
        for (WebhookInboxStore.ParkedEvent parked : due) {
            try {
                WebhookEvent event = parse(parked.provider(), parked.payload().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                process(parked.id(), event, parked.provider());
                retried++;
            } catch (Exception e) {
                log.debug("retry failed inboxId={}", parked.id());
            }
        }
        return retried;
    }
}
