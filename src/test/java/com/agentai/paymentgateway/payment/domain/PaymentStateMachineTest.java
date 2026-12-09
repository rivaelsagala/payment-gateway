package com.agentai.paymentgateway.payment.domain;

import com.agentai.paymentgateway.shared.error.ApiException;
import com.agentai.paymentgateway.shared.money.Money;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PaymentStateMachineTest {

    private Payment newPayment() {
        return Payment.create(UUID.randomUUID(), "key-" + UUID.randomUUID(), "hash",
                Money.of(100_000, "IDR"), PaymentMethod.QRIS, "simulator",
                Instant.now().plusSeconds(900), Instant.now());
    }

    @Test
    void happyPathCreatedPendingPaid() {
        Payment payment = newPayment();
        payment.markPending("SIM-1", "88123456789012", Instant.now());
        payment.markPaid(Instant.now());

        assertThat(payment.status()).isEqualTo(PaymentStatus.PAID);
    }

    @Test
    void cannotPayTwice() {
        Payment payment = newPayment();
        payment.markPending("SIM-1", "88123456789012", Instant.now());
        payment.markPaid(Instant.now());

        assertThatThrownBy(() -> payment.markPaid(Instant.now()))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("cannot move from PAID");
    }

    @Test
    void cannotExpireAPaidPayment() {
        Payment payment = newPayment();
        payment.markPending("SIM-1", "88123456789012", Instant.now());
        payment.markPaid(Instant.now());

        assertThatThrownBy(() -> payment.expire(Instant.now()))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void cannotSkipPending() {
        Payment payment = newPayment();
        assertThatThrownBy(() -> payment.markPaid(Instant.now()))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("CREATED to PAID");
    }

    @Test
    void paidIsTerminalForExpiryButNotForRefunds() {
        assertThat(PaymentStatus.PAID.isTerminal()).isFalse();
        assertThat(PaymentStatus.EXPIRED.isTerminal()).isTrue();
        assertThat(PaymentStatus.PAID.allows(PaymentStatus.PARTIALLY_REFUNDED)).isTrue();
    }
}
