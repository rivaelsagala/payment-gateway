package com.agentai.paymentgateway.webhook;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Retries parked deliveries so a late payment row heals without provider intervention. */
@Component
public class WebhookReprocessJob {

    private static final Logger log = LoggerFactory.getLogger(WebhookReprocessJob.class);

    private final WebhookProcessor processor;
    private final boolean schedulingEnabled;

    public WebhookReprocessJob(WebhookProcessor processor,
                               @Value("${app.scheduling.enabled:true}") boolean schedulingEnabled) {
        this.processor = processor;
        this.schedulingEnabled = schedulingEnabled;
    }

    @Scheduled(fixedDelayString = "${app.webhook.reprocess-interval:15000}")
    public void retryParked() {
        if (!schedulingEnabled) {
            return;
        }
        int retried = processor.retryDue(50);
        if (retried > 0) {
            log.info("reprocessed {} parked webhook(s)", retried);
        }
    }
}
