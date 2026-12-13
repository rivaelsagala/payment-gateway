package com.agentai.paymentgateway.payment.adapter.web;

import com.agentai.paymentgateway.merchant.adapter.web.ApiKeyAuthFilter;
import com.agentai.paymentgateway.payment.application.CreatePaymentService;
import com.agentai.paymentgateway.payment.application.GetPaymentService;
import com.agentai.paymentgateway.payment.application.PaymentView;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/v1/payments")
public class PaymentController {

    private final CreatePaymentService createPayment;
    private final GetPaymentService getPayment;

    public PaymentController(CreatePaymentService createPayment, GetPaymentService getPayment) {
        this.createPayment = createPayment;
        this.getPayment = getPayment;
    }

    @PostMapping
    public ResponseEntity<PaymentView> create(
            @RequestAttribute(ApiKeyAuthFilter.MERCHANT_ID_ATTRIBUTE) UUID merchantId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody CreatePaymentRequest request) {
        PaymentView view = createPayment.create(merchantId, idempotencyKey,
                new CreatePaymentService.Command(request.amountMinor(), request.currency(),
                        request.method()));
        return ResponseEntity.status(HttpStatus.CREATED).body(view);
    }

    @GetMapping
    public java.util.List<PaymentView> list(
            @RequestAttribute(ApiKeyAuthFilter.MERCHANT_ID_ATTRIBUTE) UUID merchantId,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue = "20") int limit) {
        return getPayment.recent(merchantId, limit);
    }

    @GetMapping("/{id}")
    public PaymentView get(
            @RequestAttribute(ApiKeyAuthFilter.MERCHANT_ID_ATTRIBUTE) UUID merchantId,
            @PathVariable UUID id) {
        return getPayment.byId(merchantId, id);
    }
}
