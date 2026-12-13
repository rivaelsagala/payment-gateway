package com.agentai.paymentgateway.payment.application;

import com.agentai.paymentgateway.payment.domain.PaymentRepository;
import com.agentai.paymentgateway.shared.error.ApiErrorCode;
import com.agentai.paymentgateway.shared.error.ApiException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class GetPaymentService {

    private final PaymentRepository payments;

    public GetPaymentService(PaymentRepository payments) {
        this.payments = payments;
    }

    @Transactional(readOnly = true)
    public java.util.List<PaymentView> recent(UUID merchantId, int limit) {
        int size = Math.max(1, Math.min(limit, 100));
        return payments.recent(merchantId, size).stream().map(PaymentView::from).toList();
    }

    @Transactional(readOnly = true)
    public PaymentView byId(UUID merchantId, UUID paymentId) {
        return payments.findById(paymentId)
                .filter(p -> p.merchantId().equals(merchantId))
                .map(PaymentView::from)
                .orElseThrow(() -> new ApiException(ApiErrorCode.PAYMENT_NOT_FOUND,
                        "payment " + paymentId + " not found"));
    }
}
