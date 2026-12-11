package com.agentai.paymentgateway.settlement;

import com.agentai.paymentgateway.merchant.adapter.web.ApiKeyAuthFilter;
import com.agentai.paymentgateway.shared.error.ApiErrorCode;
import com.agentai.paymentgateway.shared.error.ApiException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.UUID;

@RestController
@RequestMapping("/v1")
public class SettlementController {

    private final SettlementService settlements;
    private final String adminKey;

    public SettlementController(SettlementService settlements,
                                @Value("${app.admin-key:dev-admin-key}") String adminKey) {
        this.settlements = settlements;
        this.adminKey = adminKey;
    }

    public record ImportRequest(@NotBlank String provider, @NotNull LocalDate settlementDate,
                                @NotBlank String csv) {
    }

    @PostMapping("/settlements/import")
    public ResponseEntity<SettlementService.ImportResult> importSettlement(
            @RequestHeader(value = "X-Admin-Key", required = false) String providedKey,
            @Valid @RequestBody ImportRequest request) {
        requireAdmin(providedKey);
        var result = settlements.importCsv(request.provider(), request.settlementDate(), request.csv());
        return ResponseEntity.ok(result);
    }

    @GetMapping("/reconciliation/{date}")
    public SettlementService.Reconciliation reconciliation(
            @RequestAttribute(ApiKeyAuthFilter.MERCHANT_ID_ATTRIBUTE) UUID merchantId,
            @PathVariable LocalDate date) {
        return settlements.reconcile(date);
    }

    private void requireAdmin(String providedKey) {
        boolean matches = providedKey != null && MessageDigest.isEqual(
                providedKey.getBytes(StandardCharsets.UTF_8),
                adminKey.getBytes(StandardCharsets.UTF_8));
        if (!matches) {
            throw new ApiException(ApiErrorCode.INVALID_SIGNATURE, "missing or invalid X-Admin-Key");
        }
    }
}
