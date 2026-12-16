#!/usr/bin/env bash
# Checks that every service in the lab is healthy and that APM data
# is reaching Elasticsearch. Exit code 0 = all good, 1 = something failed.
set -euo pipefail

ES="${ES_URL:-http://localhost:9200}"
KIBANA="${KIBANA_URL:-http://localhost:5601}"
APM="${APM_URL:-http://localhost:8200}"
APP="${APP_URL:-http://localhost:8080}"
INVENTORY="${INVENTORY_URL:-http://localhost:5000}"
PAYMENT="${PAYMENT_URL:-http://localhost:3000}"

failed=0

report() { # $1 = description, $2 = 0 (ok) or 1 (failed)
  if [[ "$2" -eq 0 ]]; then
    printf '  [OK]   %s\n' "$1"
  else
    printf '  [FAIL] %s\n' "$1"
    failed=1
  fi
}

check() { # $1 = description, rest = command to run
  local description="$1"
  shift
  if "$@" >/dev/null 2>&1; then report "$description" 0; else report "$description" 1; fi
}

# shellcheck disable=SC2329  # these functions are called through check()
es_healthy()     { grep -qE '"status":"(green|yellow)"' <<< "$(curl -s "$ES/_cluster/health")"; }
# shellcheck disable=SC2329
kibana_healthy() { grep -q '"level":"available"' <<< "$(curl -s "$KIBANA/api/status")"; }
# shellcheck disable=SC2329
apm_healthy()    { grep -q '"version"' <<< "$(curl -s "$APM/")"; }
# shellcheck disable=SC2329
app_healthy()    { grep -q '"status":"UP"' <<< "$(curl -s "$APP/actuator/health")"; }
# shellcheck disable=SC2329
inventory_healthy() { grep -q '"status":"UP"' <<< "$(curl -s "$INVENTORY/health")"; }
# shellcheck disable=SC2329
payment_healthy()   { grep -q '"status":"UP"' <<< "$(curl -s "$PAYMENT/health")"; }

doc_count() { # $1 = index pattern, $2 = optional query (Lucene syntax, + for spaces)
  local n
  n=$(curl -s "$ES/$1/_count${2:+?q=$2}" | grep -o '"count":[0-9]*' | cut -d: -f2 || true)
  echo "${n:-0}"
}

echo "Service health"
check "Elasticsearch cluster is green or yellow" es_healthy
check "Kibana status is available"               kibana_healthy
check "APM Server answers"                       apm_healthy
check "order-service health is UP"               app_healthy
check "inventory-service health is UP"           inventory_healthy
check "payment-service health is UP"             payment_healthy

echo
echo "APM data in Elasticsearch"
traces=$(doc_count 'traces-apm*')
errors=$(doc_count 'logs-apm.error*')
if [[ "$traces" -gt 0 ]]; then report "Trace documents: $traces" 0; else report "Trace documents: $traces" 1; fi
if [[ "$errors" -gt 0 ]]; then report "Error documents: $errors" 0; else report "Error documents: $errors" 1; fi

for service in order-service inventory-service payment-service; do
  n=$(doc_count 'traces-apm*' "service.name:$service")
  if [[ "$n" -gt 0 ]]; then report "Traces from $service: $n" 0; else report "Traces from $service: $n" 1; fi
done

# A transaction with a parent.id was started by another service: proof that
# the trace context crossed the HTTP call (distributed tracing works)
joined=$(doc_count 'traces-apm*' 'service.name:inventory-service+AND+processor.event:transaction+AND+parent.id:*')
if [[ "$joined" -gt 0 ]]; then
  report "inventory-service transactions inside order-service traces: $joined" 0
else
  report "inventory-service transactions inside order-service traces: $joined" 1
fi

echo
if [[ "$failed" -eq 0 ]]; then
  echo "All checks passed. Open Kibana: $KIBANA/app/apm/services"
else
  echo "Some checks failed. Try: docker compose ps   and   docker compose logs <service>"
fi
exit "$failed"
