package com.agentai.paymentgateway.webhook.simulator;

import com.agentai.paymentgateway.shared.error.ApiErrorCode;
import com.agentai.paymentgateway.shared.error.ApiException;
import com.agentai.paymentgateway.webhook.WebhookEvent;
import com.agentai.paymentgateway.webhook.WebhookEventParser;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.util.Map;

/** The simulator posts our neutral event shape directly. */
@Component
public class SimulatorWebhookEventParser implements WebhookEventParser {

    private final ObjectMapper objectMapper;

    public SimulatorWebhookEventParser(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public String provider() {
        return "simulator";
    }

    @Override
    public WebhookEvent parse(byte[] rawBody) {
        try {
            return objectMapper.readValue(rawBody, WebhookEvent.class);
        } catch (JacksonException e) {
            throw new ApiException(ApiErrorCode.VALIDATION_FAILED, "invalid simulator event");
        }
    }
}
