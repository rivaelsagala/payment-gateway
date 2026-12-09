package com.agentai.paymentgateway.shared.money;

/**
 * An exact amount in minor units. IDR exponent 0, so 150000 means Rp150.000.
 * There is no floating point anywhere in the money path.
 */
public record Money(long amountMinor, MoneyCurrency currency) {

    public Money {
        if (amountMinor < 0) {
            throw new IllegalArgumentException("amount must not be negative");
        }
        if (currency == null) {
            throw new IllegalArgumentException("currency is required");
        }
    }

    public static Money of(long amountMinor, MoneyCurrency currency) {
        return new Money(amountMinor, currency);
    }

    public static Money of(long amountMinor, String currencyCode) {
        return new Money(amountMinor, MoneyCurrency.fromCode(currencyCode));
    }

    public static Money zero(MoneyCurrency currency) {
        return new Money(0, currency);
    }

    public boolean isZero() {
        return amountMinor == 0;
    }

    public boolean isPositive() {
        return amountMinor > 0;
    }

    public Money plus(Money other) {
        requireSameCurrency(other);
        return new Money(Math.addExact(amountMinor, other.amountMinor), currency);
    }

    public Money minus(Money other) {
        requireSameCurrency(other);
        return new Money(amountMinor - other.amountMinor, currency);
    }

    public boolean isGreaterThan(Money other) {
        requireSameCurrency(other);
        return amountMinor > other.amountMinor;
    }

    private void requireSameCurrency(Money other) {
        if (other.currency != currency) {
            throw new IllegalArgumentException(
                    "currency mismatch: " + currency + " vs " + other.currency);
        }
    }
}
