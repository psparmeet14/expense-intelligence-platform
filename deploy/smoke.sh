#!/usr/bin/env bash
# Post-deploy smoke test (spec: login, one read, one NL query, TLS valid).
# Run from anywhere:
#   BASE_URL=https://your.host DEMO_USER=demo DEMO_PASSWORD=... ./deploy/smoke.sh
set -euo pipefail
BASE_URL="${BASE_URL:?set BASE_URL=https://...}"
DEMO_USER="${DEMO_USER:-demo}"
DEMO_PASSWORD="${DEMO_PASSWORD:?set DEMO_PASSWORD (the demo login password)}"
JAR="$(mktemp)"
trap 'rm -f "$JAR"' EXIT
pass=0; fail=0
check() { # name expected actual
  if [ "$2" = "$3" ]; then echo "PASS  $1 ($3)"; pass=$((pass+1)); else echo "FAIL  $1 (expected $2, got $3)"; fail=$((fail+1)); fi
}

echo "== TLS =="
curl -s -o /dev/null "$BASE_URL/" && echo "PASS  certificate accepted by curl" || { echo "FAIL  TLS"; fail=$((fail+1)); }

echo "== anonymous is locked out =="
check "GET /api/months anon -> 401" 401 "$(curl -s -o /dev/null -w '%{http_code}' "$BASE_URL/api/months")"

echo "== demo login =="
curl -s -o /dev/null -c "$JAR" "$BASE_URL/api/auth/me"
XSRF=$(awk '$6=="XSRF-TOKEN" {print $7}' "$JAR")
code=$(curl -s -o /dev/null -w '%{http_code}' -b "$JAR" -c "$JAR" -H "X-XSRF-TOKEN: $XSRF" \
  --data-urlencode "username=$DEMO_USER" --data-urlencode "password=$DEMO_PASSWORD" "$BASE_URL/api/auth/login")
check "POST /api/auth/login -> 200" 200 "$code"

echo "== one read =="
check "GET /api/months -> 200" 200 "$(curl -s -o /dev/null -w '%{http_code}' -b "$JAR" "$BASE_URL/api/months")"

echo "== write is forbidden for demo =="
curl -s -o /dev/null -b "$JAR" -c "$JAR" "$BASE_URL/api/auth/me"
XSRF=$(awk '$6=="XSRF-TOKEN" {print $7}' "$JAR")
check "POST /api/transactions -> 403" 403 "$(curl -s -o /dev/null -w '%{http_code}' -b "$JAR" \
  -H "X-XSRF-TOKEN: $XSRF" -H 'Content-Type: application/json' \
  -d '{"date":"2026-01-01","amount":1,"txnType":"expense","category":"Bills"}' "$BASE_URL/api/transactions")"

echo "== one NL query (live LLM) =="
body=$(curl -s -b "$JAR" -H "X-XSRF-TOKEN: $XSRF" -H 'Content-Type: application/json' \
  -d '{"question":"how much did I spend on groceries last month?"}' "$BASE_URL/api/query")
echo "$body" | grep -q '"answer"' && { echo "PASS  /api/query returned an answer"; pass=$((pass+1)); } \
  || { echo "FAIL  /api/query: $body"; fail=$((fail+1)); }

echo; echo "$pass passed, $fail failed"
exit "$fail"
