package com.agentai.paymentgateway.webhook;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

/**
 * Inbox rows are the dedupe boundary: the unique (provider, provider_event_id) constraint makes a
 * repeated delivery a no-op, and the insert commits independently of the processing transaction.
 */
@Component
public class WebhookInboxStore {

    private final JdbcClient jdbc;

    public WebhookInboxStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public record ParkedEvent(long id, String provider, String payload) {
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Optional<Long> insertIfNew(String provider, String eventId, String payload) {
        return jdbc.sql("insert into webhook_inbox (provider, provider_event_id, payload, signature_valid, status) " +
                        "values (?, ?, ?, true, 'RECEIVED') on conflict (provider, provider_event_id) do nothing " +
                        "returning id")
                .params(provider, eventId, payload)
                .query(Long.class)
                .optional();
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markProcessed(long id) {
        jdbc.sql("update webhook_inbox set status = 'PROCESSED', processed_at = now(), last_error = null " +
                        "where id = ?")
                .param(id)
                .update();
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markParked(long id, String error, Instant nextAttempt) {
        jdbc.sql("update webhook_inbox set status = 'PARKED', attempts = attempts + 1, last_error = ?, " +
                        "next_attempt_at = ? where id = ?")
                .params(error, OffsetDateTime.ofInstant(nextAttempt, ZoneOffset.UTC), id)
                .update();
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markFailed(long id, String error) {
        jdbc.sql("update webhook_inbox set status = 'FAILED', last_error = ? where id = ?")
                .params(error, id)
                .update();
    }

    /**
     * Rows worth retrying: parked rows whose backoff expired, plus RECEIVED rows that were never
     * processed (a crash between the inbox commit and processing).
     */
    public List<ParkedEvent> dueForRetry(int limit) {
        return jdbc.sql("""
                        select id, provider, payload from webhook_inbox
                        where (status = 'PARKED' and coalesce(next_attempt_at, now()) <= now())
                           or (status = 'RECEIVED' and received_at < now() - interval '1 minute')
                        order by id
                        limit ?
                        """)
                .param(limit)
                .query((rs, rowNum) -> new ParkedEvent(rs.getLong("id"), rs.getString("provider"),
                        rs.getString("payload")))
                .list();
    }

    public String statusOf(long id) {
        return jdbc.sql("select status from webhook_inbox where id = ?").param(id)
                .query(String.class).single();
    }

    public int attempts(long id) {
        return jdbc.sql("select attempts from webhook_inbox where id = ?").param(id)
                .query(Integer.class).single();
    }
}
