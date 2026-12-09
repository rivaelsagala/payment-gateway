package com.agentai.paymentgateway.provider;

/** The provider refused the charge; the payment ends in FAILED, not an HTTP 500. */
public class ProviderDeclinedException extends RuntimeException {

    public ProviderDeclinedException(String message) {
        super(message);
    }
}
