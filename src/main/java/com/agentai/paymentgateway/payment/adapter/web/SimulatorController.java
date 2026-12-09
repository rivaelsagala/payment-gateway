package com.agentai.paymentgateway.payment.adapter.web;

import com.agentai.paymentgateway.payment.application.MarkPaymentPaidService;
import com.agentai.paymentgateway.payment.application.PaymentView;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Stands in for the payer: it marks a simulator virtual account as paid. Exists only when the
 * simulator is enabled, so a real deployment never exposes a "make this paid" button.
 */
@RestController
@RequestMapping("/v1/simulator")
@ConditionalOnProperty(name = "app.simulator.enabled", havingValue = "true", matchIfMissing = true)
public class SimulatorController {

    private final MarkPaymentPaidService markPaid;

    public SimulatorController(MarkPaymentPaidService markPaid) {
        this.markPaid = markPaid;
    }

    @PostMapping("/pay/{vaNumber}")
    public PaymentView pay(@PathVariable String vaNumber) {
        return markPaid.markPaidByVa(vaNumber);
    }
}
