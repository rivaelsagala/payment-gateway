-- Journal entries carry their business event so one payment can have several entries
-- (capture, settlement, refund) without ambiguity.
ALTER TABLE journal_entry ADD COLUMN entry_type VARCHAR(32) NOT NULL DEFAULT 'PAYMENT_PAID';
CREATE INDEX ix_journal_entry_type ON journal_entry (payment_id, entry_type);
