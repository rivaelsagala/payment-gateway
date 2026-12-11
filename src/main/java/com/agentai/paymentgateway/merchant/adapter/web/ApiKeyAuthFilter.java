package com.agentai.paymentgateway.merchant.adapter.web;

import com.agentai.paymentgateway.merchant.adapter.persistence.JdbcMerchantDirectory;
import tools.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.net.URI;
import java.util.Map;
import java.util.UUID;

/**
 * Authenticates merchant API calls with {@code X-API-Key}. Simulator, webhook, and settlement
 * import endpoints are excluded: the simulator is the local provider surface, webhooks are
 * verified by signature, and settlement import uses its own admin key.
 */
@Component
public class ApiKeyAuthFilter extends OncePerRequestFilter {

    public static final String MERCHANT_ID_ATTRIBUTE = "merchantId";
    public static final String API_KEY_HEADER = "X-API-Key";

    private final JdbcMerchantDirectory merchants;
    private final ObjectMapper objectMapper;

    public ApiKeyAuthFilter(JdbcMerchantDirectory merchants, ObjectMapper objectMapper) {
        this.merchants = merchants;
        this.objectMapper = objectMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return !path.startsWith("/v1/")
                || path.startsWith("/v1/simulator")
                || path.startsWith("/v1/webhooks")
                || path.startsWith("/v1/settlements")
                || "OPTIONS".equalsIgnoreCase(request.getMethod());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String apiKey = request.getHeader(API_KEY_HEADER);
        var merchant = merchants.authenticate(apiKey);
        if (merchant.isEmpty()) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            UUID traceId = UUID.randomUUID();
            objectMapper.writeValue(response.getOutputStream(), Map.of(
                    "type", "https://errors.payment-gateway.local/invalid_api_key",
                    "title", "Unauthorized",
                    "status", 401,
                    "detail", "missing or invalid " + API_KEY_HEADER,
                    "instance", request.getRequestURI(),
                    "code", "INVALID_SIGNATURE",
                    "traceId", traceId.toString()));
            return;
        }
        request.setAttribute(MERCHANT_ID_ATTRIBUTE, merchant.get().id());
        chain.doFilter(request, response);
    }
}
