package com.agentai.paymentgateway.settlement;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/** Lets the demo produce the provider's settlement file without external systems. */
@RestController
@RequestMapping("/v1/simulator/settlements")
@ConditionalOnProperty(name = "app.simulator.enabled", havingValue = "true", matchIfMissing = true)
public class SimulatorSettlementController {

    private final SettlementService settlements;

    public SimulatorSettlementController(SettlementService settlements) {
        this.settlements = settlements;
    }

    @GetMapping(value = "/{date}.csv", produces = "text/csv")
    public String export(@PathVariable LocalDate date) {
        return settlements.exportCsv("simulator", date);
    }
}
