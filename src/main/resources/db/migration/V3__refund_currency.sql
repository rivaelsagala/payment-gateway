-- Refunds carry their own currency so the domain never has to look up the payment.
ALTER TABLE refund ADD COLUMN currency VARCHAR(3) NOT NULL DEFAULT 'IDR';
