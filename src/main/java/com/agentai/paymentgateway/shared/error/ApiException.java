package com.agentai.paymentgateway.shared.error;

/**
 * Domain-level failure that maps to a documented {@link ApiErrorCode} and a 4xx/5xx status.
 * Never carries a stack trace or internal details into the response.
 */
public class ApiException extends RuntimeException {

    private final ApiErrorCode code;

    public ApiException(ApiErrorCode code, String detail) {
        super(detail);
        this.code = code;
    }

    public ApiErrorCode code() {
        return code;
    }
}
