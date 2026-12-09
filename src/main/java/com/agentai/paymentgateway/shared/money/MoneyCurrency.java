package com.agentai.paymentgateway.shared.money;

import java.util.Arrays;

/** ISO-4217 currencies the gateway accepts, with their minor-unit exponent. */
public enum MoneyCurrency {

    IDR(0),
    USD(2);

    private final int exponent;

    MoneyCurrency(int exponent) {
        this.exponent = exponent;
    }

    public int exponent() {
        return exponent;
    }

    public static MoneyCurrency fromCode(String code) {
        return Arrays.stream(values())
                .filter(c -> c.name().equalsIgnoreCase(code))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("unsupported currency: " + code));
    }
}
