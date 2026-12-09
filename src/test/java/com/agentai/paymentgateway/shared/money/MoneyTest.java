package com.agentai.paymentgateway.shared.money;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MoneyTest {

    @Test
    void addsAndSubtractsExactMinorUnits() {
        Money a = Money.of(100_000, "IDR");
        Money b = Money.of(40_000, "IDR");

        assertThat(a.plus(b).amountMinor()).isEqualTo(140_000);
        assertThat(a.minus(b).amountMinor()).isEqualTo(60_000);
        assertThat(a.minus(b).currency()).isEqualTo(MoneyCurrency.IDR);
    }

    @Test
    void rejectsMixedCurrencies() {
        assertThatThrownBy(() -> Money.of(1_000, "IDR").plus(Money.of(1_000, "USD")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("currency mismatch");
    }

    @Test
    void rejectsNegativeAmounts() {
        assertThatThrownBy(() -> Money.of(-1, "IDR"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void zeroIsAllowedButNotPositive() {
        Money zero = Money.zero(MoneyCurrency.USD);
        assertThat(zero.isZero()).isTrue();
        assertThat(zero.isPositive()).isFalse();
    }

    @Test
    void rejectsUnknownCurrency() {
        assertThatThrownBy(() -> Money.of(1_000, "XYZ"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("unsupported currency");
    }
}
