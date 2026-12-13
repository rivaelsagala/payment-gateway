#!/usr/bin/env bash
# End-to-end demo: charge, pay, refund, settle, reconcile.
# Requires: docker compose up -d postgres && ./mvnw spring-boot:run
set -euo pipefail

BASE="${BASE:-http://localhost:8080}"
KEY="${KEY:-sk_demo_merchant_key}"
ADMIN="${ADMIN:-dev-admin-key}"
TODAY="$(date +%F)"

j() { python3 -c "import sys,json;print(json.load(sys.stdin)$1)"; }

echo "1. create payment"
PAYMENT=$(curl -s -X POST "$BASE/v1/payments" \
  -H "X-API-Key: $KEY" -H "Idempotency-Key: demo-$RANDOM$RANDOM" \
  -H 'Content-Type: application/json' \
  -d '{"amountMinor":150000,"currency":"IDR","method":"VA_BCA"}')
echo "   $PAYMENT"
ID=$(echo "$PAYMENT" | j "['id']")
VA=$(echo "$PAYMENT" | j "['vaNumber']")

echo "2. payer pays the virtual account"
curl -s -X POST "$BASE/v1/simulator/pay/$VA" | j "['status']"

echo "3. partial refund 50.000"
curl -s -X POST "$BASE/v1/payments/$ID/refunds" \
  -H "X-API-Key: $KEY" -H "Idempotency-Key: demo-refund-$RANDOM" \
  -H 'Content-Type: application/json' -d '{"amountMinor":50000}' | j "['status']"

echo "4. settlement file for $TODAY"
CSV=$(curl -s "$BASE/v1/simulator/settlements/$TODAY.csv")
echo "$CSV" | head -3

echo "5. import settlement (admin)"
BODY=$(python3 - "$TODAY" "$CSV" <<'PY'
import json,sys
date,csv=sys.argv[1],sys.argv[2]
print(json.dumps({"provider":"simulator","settlementDate":date,"csv":csv}))
PY
)
curl -s -X POST "$BASE/v1/settlements/import" -H "X-Admin-Key: $ADMIN" \
  -H 'Content-Type: application/json' -d "$BODY" | python3 -m json.tool

echo "6. reconciliation"
curl -s "$BASE/v1/reconciliation/$TODAY" -H "X-API-Key: $KEY" | python3 -m json.tool

echo "7. trial balance"
curl -s "$BASE/v1/ledger/trial-balance" -H "X-API-Key: $KEY" | python3 -m json.tool
