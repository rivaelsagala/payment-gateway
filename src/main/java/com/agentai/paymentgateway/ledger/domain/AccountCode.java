package com.agentai.paymentgateway.ledger.domain;

/**
 * Chart of accounts. The signed shape of every journal line derives from these.
 */
public enum AccountCode {

    PROVIDER_RECEIVABLE("ASSET", Side.DEBIT),
    BANK_CASH("ASSET", Side.DEBIT),
    MERCHANT_RECEIVABLE("ASSET", Side.DEBIT),
    MERCHANT_PAYABLE("LIABILITY", Side.CREDIT),
    REFUND_CLEARING("LIABILITY", Side.CREDIT);

    private final String type;
    private final Side normalSide;

    AccountCode(String type, Side normalSide) {
        this.type = type;
        this.normalSide = normalSide;
    }

    public String type() {
        return type;
    }

    public Side normalSide() {
        return normalSide;
    }
}
