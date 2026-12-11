package com.agentai.paymentgateway.notify;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * Delivers queued merchant notifications with exponential backoff. Single-node assumption: the
 * claim bumps next_attempt_at so a concurrent poll skips the row.
 */
@Component
public class OutboxDispatcher {

    static final int MAX_ATTEMPTS = 8;
    private static final Logger log = LoggerFactory.getLogger(OutboxDispatcher.class);

    private final OutboxStore outbox;
    private final MerchantWebhookSender sender;
    private final boolean schedulingEnabled;

    public OutboxDispatcher(OutboxStore outbox, MerchantWebhookSender sender,
                            @Value("${app.scheduling.enabled:true}") boolean schedulingEnabled) {
        this.outbox = outbox;
        this.sender = sender;
        this.schedulingEnabled = schedulingEnabled;
    }

    @Scheduled(fixedDelayString = "${app.outbox.poll-interval:5000}")
    public void run() {
        if (schedulingEnabled) {
            dispatchOnce();
        }
    }

    /** Returns the number of events that reached the merchant (or had no URL to deliver to). */
    public int dispatchOnce() {
        int delivered = 0;
        for (OutboxStore.Event event : outbox.claimDue(20, Instant.now())) {
            try {
                boolean sent = sender.send(event);
                outbox.markSent(event.id());
                delivered += sent ? 1 : 0;
            } catch (Exception e) {
                int attempts = event.attempts() + 1;
                if (attempts >= MAX_ATTEMPTS) {
                    outbox.markFailed(event.id(), e.getClass().getSimpleName() + ": " + e.getMessage());
                } else {
                    long backoff = Math.min(600, 5L * (1L << attempts));
                    outbox.markRetry(event.id(), attempts,
                            Instant.now().plusSeconds(backoff),
                            e.getClass().getSimpleName() + ": " + e.getMessage());
                }
                log.warn("outbox delivery failed event={} attempts={}", event.id(), attempts);
            }
        }
        return delivered;
    }
}
