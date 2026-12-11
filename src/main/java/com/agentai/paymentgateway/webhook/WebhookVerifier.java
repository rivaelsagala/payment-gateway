package com.agentai.paymentgateway.webhook;

import java.util.Map;

/** Verifies an inbound webhook before any parsing or state change. */
public interface WebhookVerifier {

    String provider();

    /** Throws {@code ApiException(INVALID_SIGNATURE)} when the request is not authentic. */
    void verify(byte[] rawBody, Map<String, String> headers);
}
