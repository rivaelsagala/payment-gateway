package com.agentai.paymentgateway.notify;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

/**
 * Transactional outbox: events are written in the same transaction that changes the payment, so a
 * committed payment always has its notification queued.
 */
@Component
public class OutboxStore {

    private final JdbcClient jdbc;

    public OutboxStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public record Event(UUID id, String type, UUID aggregateId, String payload, int attempts) {
    }

    public void enqueue(String type, UUID aggregateId, String payloadJson) {
        jdbc.sql("insert into outbox_event (id, type, aggregate_id, payload_json, status) " +
                        "values (?, ?, ?, ?::jsonb, 'PENDING')")
                .params(UUID.randomUUID(), type, aggregateId, payloadJson)
                .update();
    }

    /** Single-node claim: bumps next_attempt_at so a concurrent poll cannot pick the same row. */
    public List<Event> claimDue(int limit, Instant now) {
        List<Event> due = jdbc.sql("""
                        select id, type, aggregate_id, payload_json::text as payload, attempts
                        from outbox_event
                        where status = 'PENDING' and next_attempt_at <= ?
                        order by next_attempt_at
                        limit ?
                        """)
                .params(OffsetDateTime.ofInstant(now, ZoneOffset.UTC), limit)
                .query((rs, rowNum) -> new Event(
                        (UUID) rs.getObject("id"), rs.getString("type"),
                        (UUID) rs.getObject("aggregate_id"), rs.getString("payload"),
                        rs.getInt("attempts")))
                .list();
        for (Event event : due) {
            jdbc.sql("update outbox_event set next_attempt_at = ? where id = ?")
                    .params(OffsetDateTime.ofInstant(now.plusSeconds(60), ZoneOffset.UTC), event.id())
                    .update();
        }
        return due;
    }

    public void markSent(UUID id) {
        jdbc.sql("update outbox_event set status = 'SENT', attempts = attempts + 1, last_error = null " +
                        "where id = ?")
                .param(id)
                .update();
    }

    public void markRetry(UUID id, int attempts, Instant nextAttempt, String error) {
        jdbc.sql("update outbox_event set attempts = ?, next_attempt_at = ?, last_error = ? where id = ?")
                .params(attempts, OffsetDateTime.ofInstant(nextAttempt, ZoneOffset.UTC), error, id)
                .update();
    }

    public void markFailed(UUID id, String error) {
        jdbc.sql("update outbox_event set status = 'FAILED', last_error = ? where id = ?")
                .params(error, id)
                .update();
    }

    public String statusOf(UUID id) {
        return jdbc.sql("select status from outbox_event where id = ?").param(id)
                .query(String.class).single();
    }
}
