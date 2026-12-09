package com.agentai.paymentgateway.ledger.adapter.web;

import com.agentai.paymentgateway.ledger.domain.AccountBalance;
import com.agentai.paymentgateway.ledger.domain.LedgerRepository;
import com.agentai.paymentgateway.merchant.adapter.web.ApiKeyAuthFilter;
import com.agentai.paymentgateway.shared.money.MoneyCurrency;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/v1/ledger")
public class LedgerController {

    private final LedgerRepository ledger;

    public LedgerController(LedgerRepository ledger) {
        this.ledger = ledger;
    }

    public record TrialBalance(String currency, List<AccountBalance> accounts, boolean balanced) {
    }

    @GetMapping("/trial-balance")
    public TrialBalance trialBalance(
            @RequestAttribute(ApiKeyAuthFilter.MERCHANT_ID_ATTRIBUTE) UUID merchantId,
            @RequestParam(defaultValue = "IDR") String currency) {
        MoneyCurrency moneyCurrency = MoneyCurrency.fromCode(currency);
        List<AccountBalance> accounts = ledger.trialBalance(moneyCurrency);
        long debits = accounts.stream().mapToLong(AccountBalance::debitMinor).sum();
        long credits = accounts.stream().mapToLong(AccountBalance::creditMinor).sum();
        return new TrialBalance(moneyCurrency.name(), accounts, debits == credits);
    }
}
