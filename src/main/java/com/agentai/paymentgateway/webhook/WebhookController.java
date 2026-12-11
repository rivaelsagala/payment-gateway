package com.agentai.paymentgateway.webhook;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Receives provider callbacks. The body is read as raw bytes: signatures are computed over exactly
 * what was sent, before any JSON parsing can normalize it.
 */
@RestController
@RequestMapping("/v1/webhooks")
public class WebhookController {

    private final WebhookProcessor processor;

    public WebhookController(WebhookProcessor processor) {
        this.processor = processor;
    }

    @PostMapping("/{provider}")
    public ResponseEntity<Map<String, String>> receive(@PathVariable String provider,
                                                       @RequestBody byte[] rawBody,
                                                       HttpServletRequest request) {
        Map<String, String> headers = new LinkedHashMap<>();
        for (String name : Collections.list(request.getHeaderNames())) {
            headers.put(name, request.getHeader(name));
        }
        processor.handle(provider, rawBody, headers);
        return ResponseEntity.ok(Map.of("status", "accepted"));
    }
}
