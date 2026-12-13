package com.agentai.paymentgateway.webhook;

/** Turns a provider's notification payload into our neutral event. */
public interface WebhookEventParser {

    String provider();

    WebhookEvent parse(byte[] rawBody);
}
