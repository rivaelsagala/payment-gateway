# Payment Gateway

A backend payment gateway built as a portfolio project: money-correct by construction, with a
double-entry ledger, idempotent APIs, verified webhooks, and reconciliation against provider
settlement files.

The goal is not to move real money — it is to show how the money path stays correct under
retries, duplicate requests, and out-of-order events.

## Status

| Phase | Scope | State |
| --- | --- | --- |
| 1 | Skeleton: web, PostgreSQL, Flyway schema, error contract, CI | done |
| 2 | Payments + double-entry ledger, simulator provider, idempotency | done |
| 3 | Inbound webhooks, outbox delivery with retries | done |
| 4 | Refunds (full and partial) with reversing journals | done |
| 5 | Settlement import and reconciliation reports | done |
| 6 | Midtrans adapter (Core API, sandbox) behind the same port | done |
| 7 | README/demo polish, OpenAPI, read-only dashboard | done |

## Architecture

```mermaid
flowchart LR
    M[Merchant] -->|REST + API key| API[Payment API]
    P[Provider] -->|signed webhook| WH[Webhook inbox]
    API --> PAY[payment module]
    WH --> PAY
    PAY --> LED[ledger module]
    PAY --> OUT[outbox / notify]
    OUT -->|signed webhook| M
    SET[settlement import] --> REC[reconciliation]
    REC --> LED
    PAY --> PORT{PaymentProvider port}
    PORT --> SIM[simulator]
    PORT --> MID[midtrans]
```

- Modular monolith, one deployable, package-per-feature with enforced boundaries.
- Money is `long` minor units plus ISO-4217 currency; no floating point anywhere.
- Every value movement is a balanced journal entry; balances are derived, never overwritten.
- Idempotency at the API, at the webhook inbox, and in the outbox dispatcher.
- Failures are RFC 7807 `application/problem+json` with a stable `code` and a `traceId`.

## Requirements

- Java 21 (this repo was developed with Temurin 21)
- Docker (PostgreSQL 16 via `compose.yaml`, Testcontainers for tests)

## Run

```bash
cp .env.example .env          # optional; defaults match compose
docker compose up -d postgres
JAVA_HOME=/path/to/jdk-21 ./mvnw spring-boot:run
curl -s localhost:8080/actuator/health
# {"status":"UP"}
```

Flyway applies the schema on startup. `ddl-auto` is `validate`: Hibernate never creates tables.

## Database access

The container publishes PostgreSQL on host port **5433** (container port stays 5432), so it does
not collide with a locally installed PostgreSQL.

| Setting | Value |
| --- | --- |
| Host | `localhost` |
| Port | `5433` |
| Database | `payment_gateway` |
| User / password | `payment_gateway` / `payment_gateway` |
| JDBC URL | `jdbc:postgresql://localhost:5433/payment_gateway` |

DBeaver: *New Database Connection → PostgreSQL*, fill the values above, **Test Connection**
(download the driver when prompted), **Finish**. The schema has 13 domain tables under
`public` plus `flyway_schema_history`. These credentials are local development only.

## Try the flow

Seed data includes one merchant with the API key `sk_demo_merchant_key` (local dev only).

```bash
# 1. create a payment (idempotency key is required)
curl -s -X POST localhost:8080/v1/payments \
  -H 'X-API-Key: sk_demo_merchant_key' \
  -H 'Idempotency-Key: demo-1' \
  -H 'Content-Type: application/json' \
  -d '{"amountMinor":150000,"currency":"IDR","method":"VA_BCA"}'

# 2. the payer pays the virtual account (simulator only)
curl -s -X POST localhost:8080/v1/simulator/pay/<vaNumber>

# 3. read the ledger
curl -s localhost:8080/v1/ledger/trial-balance -H 'X-API-Key: sk_demo_merchant_key'
```

Repeating step 1 with the same `Idempotency-Key` and body returns the stored response and
creates nothing new; the same key with a different body is `409`. A replay returns the response
as of creation, so read the payment again for its current status.

## Webhooks

Inbound callbacks are verified **before** parsing, over the exact bytes received:

```
POST /v1/webhooks/simulator
X-Signature: t=<epoch-seconds>,v1=<hex hmac-sha256(secret, "t.body")>
```

- Signature timestamp must be within 5 minutes (`app.webhook.tolerance`).
- Every event lands in `webhook_inbox`; the unique `(provider, provider_event_id)` makes a repeated
  delivery a no-op.
- A callback for a payment that does not exist yet is parked and retried with backoff by a
  scheduled job, so a lost-then-found payment heals without provider intervention.
- A paid callback enqueues `payment.paid` in the outbox. The dispatcher signs deliveries to the
  merchant with `X-Signature` and `X-Event-Id`, retrying with exponential backoff.

## Refunds

```bash
curl -s -X POST localhost:8080/v1/payments/<paymentId>/refunds \
  -H 'X-API-Key: sk_demo_merchant_key' \
  -H 'Idempotency-Key: refund-1' \
  -H 'Content-Type: application/json' \
  -d '{"amountMinor":75000}'
```

Omit `amountMinor` to refund the remaining captured amount.

- Refunds are allowed on `PAID`, `SETTLED`, and `PARTIALLY_REFUNDED`; anything else is `409`.
- The sum of successful refunds can never exceed the captured amount (`422 REFUND_EXCEEDS_CAPTURE`).
- A full refund moves the payment to `REFUNDED`, a partial one to `PARTIALLY_REFUNDED`.
- Ledger: before settlement `DR MERCHANT_PAYABLE / CR PROVIDER_RECEIVABLE`; after settlement
  `DR MERCHANT_RECEIVABLE / CR BANK_CASH`.
- The same `Idempotency-Key` returns the original refund; the same key with a different amount
  is `409`.

## Settlement and reconciliation

```bash
# 1. provider settlement file (simulator)
curl -s localhost:8080/v1/simulator/settlements/2026-12-11.csv

# 2. import it (admin key, seeded as dev-admin-key in .env)
curl -s -X POST localhost:8080/v1/settlements/import \
  -H 'X-Admin-Key: dev-admin-key' -H 'Content-Type: application/json' \
  -d '{"provider":"simulator","settlementDate":"2026-12-11","csv":"type,provider_ref,amount_minor,fee_minor,settled_at\n..."}'

# 3. explain every difference
curl -s localhost:8080/v1/reconciliation/2026-12-11 -H 'X-API-Key: sk_demo_merchant_key'
```

- A capture row settles the payment and posts `DR BANK_CASH (net) + DR MERCHANT_PAYABLE (fee) / CR
  PROVIDER_RECEIVABLE (gross)`.
- A `PAID` payment missing from the file is `missing_in_settlement`; a report row with no payment
  is `missing_in_system`; a wrong amount is `amount_mismatch`; repeated refs are `duplicate_refs`.
- A report row for a payment we never saw as paid is a recovery: it is marked paid (with a ledger
  entry) and settled, counted as `recovered`.
- Importing the same date twice is `409 SETTLEMENT_ALREADY_IMPORTED`.

## Switching provider

`PAYMENT_PROVIDER` selects the adapter (`simulator` by default):

```bash
PAYMENT_PROVIDER=midtrans \
MIDTRANS_SERVER_KEY=<sandbox server key> \
MIDTRANS_BASE_URL=https://api.sandbox.midtrans.com \
./mvnw spring-boot:run
```

The Midtrans adapter uses **Core API** (`/v2/charge`) — not Snap — because Snap returns a token,
not a virtual account. Mapping:

| Method | Midtrans request | Result |
| --- | --- | --- |
| `VA_BCA` / `VA_BNI` / `VA_BRI` / `VA_MANDIRI` | `bank_transfer` + `bank` | `va_numbers[0].va_number` |
| `QRIS` | `qris` | QR actions, no VA |

Inbound notifications are verified with Midtrans' formula:
`SHA512(order_id + status_code + gross_amount + serverKey)`. `order_id` is our payment id, so a
timed-out charge is resolved with `GET /v2/{order_id}/status` instead of re-charging.

Contract tests run against a local HTTP stub (`MidtransProviderTest`), so no sandbox account is
needed; the live check is a one-line config change once a key exists.

## Dashboard and API docs

- Read-only dashboard: **http://localhost:8080/dashboard.html** (paste the demo API key; it lists
  payments, the trial balance and reconciliation for a date). The key stays in your browser.
- OpenAPI description: **http://localhost:8080/openapi.yaml**
- One-command walkthrough: `scripts/demo.sh` (create → pay → refund → settle → reconcile).

## Test

```bash
JAVA_HOME=/path/to/jdk-21 ./mvnw verify
```

Tests start a real PostgreSQL 16 container. There is no H2 profile and there will not be one:
the schema uses `timestamptz`, partial unique indexes, and check constraints that H2 does not
reproduce faithfully.

## Layout

```
src/main/java/com/agentai/paymentgateway
├── shared/          # money, ids, clock, problem+json error contract
├── payment/         # payment lifecycle, state machine, idempotency
├── ledger/          # accounts, journal entries, trial balance
├── provider/        # PaymentProvider port + simulator (midtrans in phase 6)
├── webhook/         # signature verification, inbox dedupe, reprocess job
├── notify/          # outbox dispatcher, signed merchant webhooks
├── settlement/      # (phase 5) settlement import and reconciliation
└── merchant/        # API-key identity for merchants
```

## Error contract

Every failure returns `application/problem+json`:

```json
{
  "type": "https://errors.payment-gateway.local/payment_not_found",
  "title": "Not Found",
  "status": 404,
  "detail": "payment 42 not found",
  "instance": "/v1/payments/42",
  "code": "PAYMENT_NOT_FOUND",
  "traceId": "3f6f0f0e-..."
}
```

## Security notes

- No credentials in the repository. `.env` is ignored; `.env.example` documents the variables.
- API keys are stored as SHA-256 hashes with a server-side pepper; merchant webhook secrets are
  stored AES-GCM-encrypted.
- Inbound webhooks are verified over the raw body with a timestamp tolerance window and deduped
  by provider event id.
- Card data is out of scope: this gateway never stores PANs.

## License

MIT
