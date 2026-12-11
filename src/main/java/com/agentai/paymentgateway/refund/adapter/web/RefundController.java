package com.agentai.paymentgateway.refund.adapter.web;

import com.agentai.paymentgateway.merchant.adapter.web.ApiKeyAuthFilter;
import com.agentai.paymentgateway.refund.application.RefundService;
import com.agentai.paymentgateway.refund.application.RefundView;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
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

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/v1/payments/{paymentId}/refunds")
public class RefundController {

    private final RefundService refunds;

    public RefundController(RefundService refunds) {
        this.refunds = refunds;
    }

    public record RefundRequest(@Min(value = 1, message = "amountMinor must be at least 1")
                                Long amountMinor) {
    }

    @PostMapping
    public ResponseEntity<RefundView> refund(
            @RequestAttribute(ApiKeyAuthFilter.MERCHANT_ID_ATTRIBUTE) UUID merchantId,
            @PathVariable UUID paymentId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody(required = false) RefundRequest request) {
        Long amount = request == null ? null : request.amountMinor();
        RefundView view = refunds.refund(merchantId, paymentId, idempotencyKey, amount);
        return ResponseEntity.status(HttpStatus.CREATED).body(view);
    }

    @GetMapping
    public List<RefundView> list(
            @RequestAttribute(ApiKeyAuthFilter.MERCHANT_ID_ATTRIBUTE) UUID merchantId,
            @PathVariable UUID paymentId) {
        return refunds.list(merchantId, paymentId);
    }
}
