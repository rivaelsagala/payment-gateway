-- v1 schema for the payment gateway portfolio project.
-- Money is stored as BIGINT minor units; currency is ISO-4217 CHAR(3).
-- All timestamps are timestamptz and are read as Instant.

CREATE TABLE merchant (
    id                 UUID PRIMARY KEY,
    name               TEXT        NOT NULL,
    api_key_prefix     VARCHAR(16) NOT NULL,
    api_key_hash       VARCHAR(64) NOT NULL,
    status             VARCHAR(20) NOT NULL,
    webhook_url        TEXT,
    webhook_secret_enc TEXT,
    created_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ux_merchant_api_key_prefix UNIQUE (api_key_prefix),
    CONSTRAINT ck_merchant_status CHECK (status IN ('ACTIVE', 'DISABLED'))
);

CREATE TABLE payment (
    id              UUID PRIMARY KEY,
    merchant_id     UUID         NOT NULL REFERENCES merchant (id),
    idempotency_key VARCHAR(128) NOT NULL,
    request_hash    VARCHAR(64)  NOT NULL,
    amount_minor    BIGINT       NOT NULL,
    currency        CHAR(3)      NOT NULL,
    method          VARCHAR(32)  NOT NULL,
    status          VARCHAR(32)  NOT NULL,
    provider        VARCHAR(32)  NOT NULL,
    provider_ref    VARCHAR(64),
    va_number       VARCHAR(64),
    expires_at      TIMESTAMPTZ,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    version         BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT ux_payment_merchant_idempotency UNIQUE (merchant_id, idempotency_key),
    CONSTRAINT ck_payment_amount_positive CHECK (amount_minor > 0),
    CONSTRAINT ck_payment_status CHECK (status IN
        ('CREATED', 'PENDING', 'PAID', 'SETTLED', 'EXPIRED', 'FAILED',
         'PARTIALLY_REFUNDED', 'REFUNDED'))
);

CREATE INDEX ix_payment_status ON payment (status);
CREATE INDEX ix_payment_created_at ON payment (created_at);
CREATE UNIQUE INDEX ux_payment_provider_ref ON payment (provider, provider_ref)
    WHERE provider_ref IS NOT NULL;

CREATE TABLE payment_event (
    id            BIGSERIAL PRIMARY KEY,
    payment_id    UUID        NOT NULL REFERENCES payment (id),
    from_status   VARCHAR(32),
    to_status     VARCHAR(32) NOT NULL,
    actor         VARCHAR(32) NOT NULL,
    reason        VARCHAR(64),
    metadata_json JSONB,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX ix_payment_event_payment ON payment_event (payment_id, created_at);

CREATE TABLE idempotency_record (
    merchant_id     UUID         NOT NULL REFERENCES merchant (id),
    key             VARCHAR(128) NOT NULL,
    request_hash    VARCHAR(64)  NOT NULL,
    response_status INTEGER,
    response_body   TEXT,
    resource_id     UUID,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    PRIMARY KEY (merchant_id, key)
);

CREATE TABLE refund (
    id              UUID PRIMARY KEY,
    payment_id      UUID         NOT NULL REFERENCES payment (id),
    idempotency_key VARCHAR(128) NOT NULL,
    amount_minor    BIGINT       NOT NULL,
    status          VARCHAR(20)  NOT NULL,
    provider_ref    VARCHAR(64),
    post_settlement BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    version         BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT ux_refund_payment_idempotency UNIQUE (payment_id, idempotency_key),
    CONSTRAINT ck_refund_amount_positive CHECK (amount_minor > 0),
    CONSTRAINT ck_refund_status CHECK (status IN
        ('REQUESTED', 'PROCESSING', 'SUCCEEDED', 'FAILED'))
);

CREATE TABLE account (
    id          UUID PRIMARY KEY,
    code        VARCHAR(64) NOT NULL,
    type        VARCHAR(16) NOT NULL,
    normal_side VARCHAR(6)  NOT NULL,
    currency    CHAR(3)     NOT NULL,
    CONSTRAINT ux_account_code_currency UNIQUE (code, currency),
    CONSTRAINT ck_account_type CHECK (type IN ('ASSET', 'LIABILITY', 'EQUITY', 'REVENUE', 'EXPENSE')),
    CONSTRAINT ck_account_side CHECK (normal_side IN ('DEBIT', 'CREDIT'))
);

CREATE TABLE journal_entry (
    id          UUID PRIMARY KEY,
    description TEXT        NOT NULL,
    payment_id  UUID REFERENCES payment (id),
    refund_id   UUID REFERENCES refund (id),
    external_ref VARCHAR(64),
    occurred_at TIMESTAMPTZ NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX ix_journal_entry_payment ON journal_entry (payment_id);
CREATE INDEX ix_journal_entry_refund ON journal_entry (refund_id);

CREATE TABLE journal_line (
    id          BIGSERIAL PRIMARY KEY,
    entry_id    UUID        NOT NULL REFERENCES journal_entry (id),
    account_id  UUID        NOT NULL REFERENCES account (id),
    side        VARCHAR(6)  NOT NULL,
    amount_minor BIGINT     NOT NULL,
    currency    CHAR(3)     NOT NULL,
    CONSTRAINT ck_journal_line_side CHECK (side IN ('DEBIT', 'CREDIT')),
    CONSTRAINT ck_journal_line_amount_positive CHECK (amount_minor > 0)
);

CREATE INDEX ix_journal_line_entry ON journal_line (entry_id);
CREATE INDEX ix_journal_line_account ON journal_line (account_id);

CREATE TABLE webhook_inbox (
    id                BIGSERIAL PRIMARY KEY,
    provider          VARCHAR(32)  NOT NULL,
    provider_event_id VARCHAR(128) NOT NULL,
    payload           TEXT         NOT NULL,
    signature_valid   BOOLEAN      NOT NULL,
    status            VARCHAR(16)  NOT NULL,
    attempts          INTEGER      NOT NULL DEFAULT 0,
    next_attempt_at   TIMESTAMPTZ,
    last_error        TEXT,
    received_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    processed_at      TIMESTAMPTZ,
    CONSTRAINT ux_webhook_inbox_event UNIQUE (provider, provider_event_id),
    CONSTRAINT ck_webhook_inbox_status CHECK (status IN ('RECEIVED', 'PROCESSED', 'PARKED', 'FAILED'))
);

CREATE INDEX ix_webhook_inbox_parked ON webhook_inbox (status, next_attempt_at);

CREATE TABLE outbox_event (
    id            UUID PRIMARY KEY,
    type          VARCHAR(64) NOT NULL,
    aggregate_id  UUID        NOT NULL,
    payload_json  JSONB       NOT NULL,
    attempts      INTEGER     NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    status        VARCHAR(16) NOT NULL,
    last_error    TEXT,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_outbox_status CHECK (status IN ('PENDING', 'SENT', 'FAILED'))
);

CREATE INDEX ix_outbox_due ON outbox_event (status, next_attempt_at);

CREATE TABLE settlement_report (
    id              UUID PRIMARY KEY,
    provider        VARCHAR(32) NOT NULL,
    settlement_date DATE        NOT NULL,
    file_name       TEXT,
    imported_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ux_settlement_provider_date UNIQUE (provider, settlement_date)
);

CREATE TABLE settlement_line (
    id           BIGSERIAL PRIMARY KEY,
    report_id    UUID        NOT NULL REFERENCES settlement_report (id),
    type         VARCHAR(16) NOT NULL,
    provider_ref VARCHAR(64) NOT NULL,
    amount_minor BIGINT      NOT NULL,
    fee_minor    BIGINT      NOT NULL DEFAULT 0,
    settled_at   TIMESTAMPTZ NOT NULL,
    CONSTRAINT ck_settlement_line_type CHECK (type IN ('CAPTURE', 'REFUND'))
);

CREATE INDEX ix_settlement_line_ref ON settlement_line (provider_ref);

CREATE TABLE reconciliation_run (
    id                   UUID PRIMARY KEY,
    run_date             DATE        NOT NULL,
    missing_in_settlement INTEGER    NOT NULL DEFAULT 0,
    missing_in_system     INTEGER    NOT NULL DEFAULT 0,
    amount_mismatch       INTEGER    NOT NULL DEFAULT 0,
    duplicate_refs        INTEGER    NOT NULL DEFAULT 0,
    recovered             INTEGER    NOT NULL DEFAULT 0,
    created_at           TIMESTAMPTZ NOT NULL DEFAULT now()
);
