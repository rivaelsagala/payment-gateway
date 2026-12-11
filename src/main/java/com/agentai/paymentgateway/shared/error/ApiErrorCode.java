package com.agentai.paymentgateway.shared.error;

import org.springframework.http.HttpStatus;

/**
 * Stable, documented error codes returned in the {@code code} property of a problem+json body.
 */
public enum ApiErrorCode {

    PAYMENT_NOT_FOUND(HttpStatus.NOT_FOUND),
    INVALID_TRANSITION(HttpStatus.CONFLICT),
    IDEMPOTENCY_CONFLICT(HttpStatus.CONFLICT),
    CONCURRENT_MODIFICATION(HttpStatus.CONFLICT),
    SETTLEMENT_ALREADY_IMPORTED(HttpStatus.CONFLICT),
    REFUND_EXCEEDS_CAPTURE(HttpStatus.UNPROCESSABLE_ENTITY),
    INVALID_SIGNATURE(HttpStatus.UNAUTHORIZED),
    VALIDATION_FAILED(HttpStatus.BAD_REQUEST),
    NOT_FOUND(HttpStatus.NOT_FOUND),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR);

    private final HttpStatus status;

    ApiErrorCode(HttpStatus status) {
        this.status = status;
    }

    public HttpStatus status() {
        return status;
    }
}
