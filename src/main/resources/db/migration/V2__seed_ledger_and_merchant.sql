-- Widen currency columns to varchar so the JPA mapping and the schema agree.
ALTER TABLE payment ALTER COLUMN currency TYPE VARCHAR(3);
ALTER TABLE account ALTER COLUMN currency TYPE VARCHAR(3);
ALTER TABLE journal_line ALTER COLUMN currency TYPE VARCHAR(3);

-- Chart of accounts for IDR. Fixed ids keep tests and seeds stable.
INSERT INTO account (id, code, type, normal_side, currency) VALUES
    ('00000000-0000-0000-0000-000000000101', 'PROVIDER_RECEIVABLE', 'ASSET',     'DEBIT',  'IDR'),
    ('00000000-0000-0000-0000-000000000102', 'BANK_CASH',           'ASSET',     'DEBIT',  'IDR'),
    ('00000000-0000-0000-0000-000000000103', 'MERCHANT_RECEIVABLE', 'ASSET',     'DEBIT',  'IDR'),
    ('00000000-0000-0000-0000-000000000104', 'MERCHANT_PAYABLE',    'LIABILITY', 'CREDIT', 'IDR'),
    ('00000000-0000-0000-0000-000000000105', 'REFUND_CLEARING',     'LIABILITY', 'CREDIT', 'IDR');

-- Demo merchant. API key: sk_demo_merchant_key (pepper default "dev-pepper").
-- The stored value is SHA-256(pepper || '|' || key); the raw key is never stored.
INSERT INTO merchant (id, name, api_key_prefix, api_key_hash, status) VALUES
    ('00000000-0000-0000-0000-000000000001', 'Demo Merchant', 'demo',
     encode(sha256(('dev-pepper' || '|' || 'sk_demo_merchant_key')::bytea), 'hex'), 'ACTIVE');
