package com.agentai.paymentgateway.shared.error;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Test-only controller used to exercise the error contract without business code. */
@RestController
@RequestMapping("/probe")
class ProbeController {

    record ProbeRequest(@NotBlank String name) {
    }

    @GetMapping("/missing")
    void missing() {
        throw new ApiException(ApiErrorCode.PAYMENT_NOT_FOUND, "payment 42 not found");
    }

    @PostMapping("/validate")
    ProbeRequest validate(@Valid @RequestBody ProbeRequest request) {
        return request;
    }

    @GetMapping("/boom")
    void boom() {
        throw new IllegalStateException("boom");
    }
}
