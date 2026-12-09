package com.agentai.paymentgateway.payment.application;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

/**
 * Idempotency records are reserved before the charge is attempted. The unique primary key makes
 * the reservation atomic across concurrent requests and across instances.
 */
@Component
public class IdempotencyStore {

    private final JdbcClient jdbc;

    public IdempotencyStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public record Record(String requestHash, Integer responseStatus, String responseBody,
                         UUID resourceId) {

        public boolean hasResponse() {
            return responseBody != null && responseStatus != null;
        }
    }

    public Optional<Record> find(UUID merchantId, String key) {
        return jdbc.sql("select request_hash, response_status, response_body, resource_id " +
                        "from idempotency_record where merchant_id = ? and key = ?")
                .params(merchantId, key)
                .query((rs, rowNum) -> new Record(
                        rs.getString("request_hash"),
                        (Integer) rs.getObject("response_status"),
                        rs.getString("response_body"),
                        (UUID) rs.getObject("resource_id")))
                .optional();
    }

    public boolean tryReserve(UUID merchantId, String key, String requestHash) {
        int inserted = jdbc.sql("insert into idempotency_record (merchant_id, key, request_hash) " +
                        "values (?, ?, ?) on conflict (merchant_id, key) do nothing")
                .params(merchantId, key, requestHash)
                .update();
        return inserted == 1;
    }

    public void complete(UUID merchantId, String key, int status, String body, UUID resourceId) {
        jdbc.sql("update idempotency_record set response_status = ?, response_body = ?, resource_id = ? " +
                        "where merchant_id = ? and key = ?")
                .params(status, body, resourceId, merchantId, key)
                .update();
    }
}
